package com.appbucket.tvremote.core;

import java.io.Closeable;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;

/** First-time pairing: the TV shows a 6-character code and the user types it in. */
public final class Pairing implements Closeable {
    public static final int PORT = 6467;

    /** The code doesn't match what the TV is showing. The user can type it again. */
    public static final class WrongCode extends IOException {
        WrongCode() { super("wrong code"); }
    }

    private static final int PAIRING_REQUEST = 10, PAIRING_REQUEST_ACK = 11, OPTIONS = 20, CONFIGURATION = 30,
            CONFIGURATION_ACK = 31, SECRET = 40, SECRET_ACK = 41;

    private final Identity me;
    private final SSLSocket socket;
    private final X509Certificate tv;

    /** Connects and makes the TV show its code. Returns once the code is on the TV screen. */
    public Pairing(Dialer dialer, Identity me, String host, String phoneName)
            throws IOException, GeneralSecurityException {
        this.me = me;
        socket = Dialer.tls(dialer, me, host, PORT);
        try {
            tv = Dialer.peer(socket);
            send(PAIRING_REQUEST, new Pb().str(1, "atvremote").str(2, phoneName));
            while (true) {
                Pb.Msg m = receive();
                Pb hex6 = new Pb().num(1, 3).num(2, 6);
                if (m.has(PAIRING_REQUEST_ACK)) send(OPTIONS, new Pb().msg(1, hex6).num(3, 1));
                else if (m.has(OPTIONS)) send(CONFIGURATION, new Pb().msg(1, hex6).num(2, 1));
                else if (m.has(CONFIGURATION_ACK)) break;
                else throw new IOException("unexpected pairing message");
            }
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    /** Sends the code. After {@link WrongCode} this can be called again with a new one. */
    public void submit(String code) throws IOException, GeneralSecurityException {
        byte[] secret = secret(code, (RSAPublicKey) me.cert.getPublicKey(), (RSAPublicKey) tv.getPublicKey());
        send(SECRET, new Pb().bytes(1, secret));
        if (!receive().has(SECRET_ACK)) throw new IOException("TV did not accept the code");
    }

    static byte[] secret(String code, RSAPublicKey client, RSAPublicKey server)
            throws WrongCode, GeneralSecurityException {
        if (!code.matches("[0-9A-Fa-f]{6}")) throw new WrongCode();
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        h.update(raw(client.getModulus()));
        h.update(raw(client.getPublicExponent()));
        h.update(raw(server.getModulus()));
        h.update(raw(server.getPublicExponent()));
        h.update((byte) Integer.parseInt(code.substring(2, 4), 16));
        h.update((byte) Integer.parseInt(code.substring(4, 6), 16));
        byte[] r = h.digest();
        // The first two characters are a checksum, so typing mistakes are caught before the TV sees them.
        if ((r[0] & 0xFF) != Integer.parseInt(code.substring(0, 2), 16)) throw new WrongCode();
        return r;
    }

    /** Big-endian bytes without the extra sign byte that BigInteger adds. */
    private static byte[] raw(BigInteger v) {
        byte[] b = v.toByteArray();
        return b.length > 1 && b[0] == 0 ? java.util.Arrays.copyOfRange(b, 1, b.length) : b;
    }

    private void send(int field, Pb body) throws IOException {
        Pb.send(socket.getOutputStream(), new Pb().num(1, 2).num(2, 200).msg(field, body).done());
    }

    private Pb.Msg receive() throws IOException {
        Pb.Msg m = Pb.receive(socket.getInputStream());
        if (m.num(2) != 200) throw new IOException("TV answered with status " + m.num(2));
        return m;
    }

    @Override public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }

    /** What a TV says about itself in its certificate: {name, MAC address}; either can be empty. */
    public static String[] describe(X509Certificate cert) {
        Matcher m = Pattern.compile("CN=(\"[^\"]*\"|[^,]*)").matcher(cert.getSubjectDN().getName());
        if (!m.find()) return new String[] {"", ""};
        String[] parts = m.group(1).replace("\"", "").split("/");
        String last = parts[parts.length - 1].trim();
        boolean mac = last.matches("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}");
        String name = parts.length > 1 ? parts[parts.length - 2].trim() : mac ? "" : last;
        return new String[] {name, mac ? last : ""};
    }

    /** Reads a TV's name and MAC address without starting to pair. */
    public static String[] identify(Dialer d, Identity me, String host) throws IOException, GeneralSecurityException {
        try (SSLSocket s = Dialer.tls(d, me, host, PORT)) {
            return describe(Dialer.peer(s));
        }
    }
}
