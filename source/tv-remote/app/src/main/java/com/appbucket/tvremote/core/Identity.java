package com.appbucket.tvremote.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * This phone's own key and self-signed certificate. The TV remembers the certificate when the
 * phone is paired, so the same one has to be used for every later connection.
 */
public final class Identity {
    public final PrivateKey key;
    public final X509Certificate cert;

    private Identity(PrivateKey key, X509Certificate cert) {
        this.key = key;
        this.cert = cert;
    }

    public static Identity load(byte[] pkcs8, byte[] certDer) throws GeneralSecurityException {
        return new Identity(
                KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8)), parse(certDer));
    }

    public static Identity create(String name) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();

        byte[] sha256Rsa = seq(oid(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), der(0x05));
        byte[] dn = seq(der(0x31, seq(oid(0x55, 0x04, 0x03), der(0x0C, name.getBytes(StandardCharsets.UTF_8)))));
        long now = System.currentTimeMillis();
        // Starts a day early so a TV whose clock is a little behind still accepts it.
        byte[] validity = seq(time(now - 86400000L), time(now + 20L * 365 * 86400000L));
        byte[] basic = seq(oid(0x55, 0x1D, 0x13), der(0x04, seq(der(0x01, new byte[] {(byte) 0xFF}))));
        byte[] san = seq(oid(0x55, 0x1D, 0x11),
                der(0x04, seq(der(0x82, name.getBytes(StandardCharsets.US_ASCII)))));
        byte[] serial = new BigInteger(63, new SecureRandom()).add(BigInteger.ONE).toByteArray();
        byte[] tbs = seq(der(0xA0, der(0x02, new byte[] {2})), der(0x02, serial), sha256Rsa, dn, validity, dn,
                kp.getPublic().getEncoded(), der(0xA3, seq(basic, san)));

        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        return new Identity(kp.getPrivate(),
                parse(seq(tbs, sha256Rsa, der(0x03, new byte[] {0}, s.sign()))));
    }

    private static X509Certificate parse(byte[] der) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    private static byte[] time(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String t = f.format(new Date(ms));
        // X.509 wants the short form before 2050 and the long form after.
        return Integer.parseInt(t.substring(0, 4)) < 2050
                ? der(0x17, t.substring(2).getBytes(StandardCharsets.US_ASCII))
                : der(0x18, t.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] oid(int... b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = (byte) b[i];
        return der(0x06, r);
    }

    private static byte[] seq(byte[]... parts) {
        return der(0x30, parts);
    }

    private static byte[] der(int tag, byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        if (len < 128) o.write(len);
        else if (len < 256) { o.write(0x81); o.write(len); }
        else { o.write(0x82); o.write(len >> 8); o.write(len); }
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    /**
     * TLS that shows our certificate. TVs use self-signed certificates, so there is no authority to
     * check them against: the pairing code proves which TV it is, and {@link RemoteClient} then
     * accepts only the certificate it saw first.
     */
    public SSLContext tls() throws GeneralSecurityException {
        KeyManager km = new X509ExtendedKeyManager() {
            @Override public String chooseClientAlias(String[] t, Principal[] i, Socket s) { return "me"; }
            @Override public String chooseEngineClientAlias(String[] t, Principal[] i, SSLEngine e) { return "me"; }
            @Override public String[] getClientAliases(String t, Principal[] i) { return new String[] {"me"}; }
            @Override public X509Certificate[] getCertificateChain(String a) { return new X509Certificate[] {cert}; }
            @Override public PrivateKey getPrivateKey(String a) { return key; }
            @Override public String[] getServerAliases(String t, Principal[] i) { return null; }
            @Override public String chooseServerAlias(String t, Principal[] i, Socket s) { return null; }
        };
        TrustManager tm = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
            @Override public void checkServerTrusted(X509Certificate[] c, String a) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(new KeyManager[] {km}, new TrustManager[] {tm}, null);
        return ctx;
    }

    public static String fingerprint(X509Certificate c) throws GeneralSecurityException {
        StringBuilder b = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(c.getEncoded())) {
            b.append(String.format(Locale.US, "%02x", x));
        }
        return b.toString();
    }
}
