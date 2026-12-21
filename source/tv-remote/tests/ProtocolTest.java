import com.appbucket.tvremote.core.*;
import com.appbucket.tvremote.core.Identity;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Runs the real app code against a pretend TV: java -cp classes ProtocolTest */
public class ProtocolTest {
    static final Set<String> paired = ConcurrentHashMap.newKeySet();
    static final BlockingQueue<String> tvSaw = new LinkedBlockingQueue<>();
    static final BlockingQueue<String> shown = new LinkedBlockingQueue<>();
    static final BlockingQueue<String> app = new LinkedBlockingQueue<>();
    static volatile SSLSocket live;
    static Identity tvId;

    static SSLServerSocket listen(int port, boolean onlyPaired, String proto) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12"); ks.load(null);
        ks.setKeyEntry("tv", tvId.key, new char[0], new java.security.cert.Certificate[]{tvId.cert});
        KeyManagerFactory k = KeyManagerFactory.getInstance("SunX509"); k.init(ks, new char[0]);
        TrustManager t = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) throws java.security.cert.CertificateException {
                try { c[0].verify(c[0].getPublicKey());
                    if (onlyPaired && !paired.contains(Identity.fingerprint(c[0]))) throw new java.security.cert.CertificateException("unknown phone");
                } catch (GeneralSecurityException e) { throw new java.security.cert.CertificateException(e); }
            }
            public void checkServerTrusted(X509Certificate[] c, String a) {}
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext x = SSLContext.getInstance("TLS"); x.init(k.getKeyManagers(), new TrustManager[]{t}, null);
        SSLServerSocket s = (SSLServerSocket) x.getServerSocketFactory().createServerSocket(port);
        s.setNeedClientAuth(true); s.setEnabledProtocols(new String[]{proto});
        return s;
    }
    interface Conn { void run(SSLSocket s) throws Exception; }
    static void serve(SSLServerSocket ss, Conn c) {
        Thread t = new Thread(() -> { while (true) try { SSLSocket s = (SSLSocket) ss.accept();
            new Thread(() -> { try { c.run(s); } catch (Exception e) { } finally { try { s.close(); } catch (IOException e) {} } }).start();
        } catch (IOException e) { return; } }); t.setDaemon(true); t.start();
    }
    static byte[] strip(java.math.BigInteger b) { byte[] r = b.toByteArray(); return r[0] == 0 ? Arrays.copyOfRange(r, 1, r.length) : r; }
    static void out(SSLSocket s, int f, Pb p) throws IOException { Pb.send(s.getOutputStream(), new Pb().num(1, 2).num(2, 200).msg(f, p).done()); }
    static void raw(SSLSocket s, int f, Pb p) throws IOException { synchronized (s) { Pb.send(s.getOutputStream(), new Pb().msg(f, p).done()); } }

    static void pairTv(SSLSocket s) throws Exception {
        InputStream in = s.getInputStream();
        Pb.Msg m = Pb.receive(in); check(m.num(1) == 2 && m.num(2) == 200 && m.msg(10).str(1).equals("atvremote"), "pairing request");
        tvSaw.add("client " + m.msg(10).str(2)); out(s, 11, new Pb());
        m = Pb.receive(in); check(m.msg(20).msg(1).num(1) == 3 && m.msg(20).msg(1).num(2) == 6 && m.msg(20).num(3) == 1, "options");
        out(s, 20, new Pb().msg(1, new Pb().num(1, 3).num(2, 6)).num(3, 1));
        m = Pb.receive(in); check(m.msg(30).msg(1).num(1) == 3 && m.msg(30).num(2) == 1, "configuration"); out(s, 31, new Pb());
        X509Certificate c = (X509Certificate) s.getSession().getPeerCertificates()[0];
        byte[] nonce = new byte[2]; new SecureRandom().nextBytes(nonce);
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        for (X509Certificate q : new X509Certificate[]{c, tvId.cert}) { RSAPublicKey p = (RSAPublicKey) q.getPublicKey(); h.update(strip(p.getModulus())); h.update(strip(p.getPublicExponent())); }
        h.update(nonce); byte[] want = h.digest();
        shown.add(String.format("%02X%02X%02X", want[0], nonce[0], nonce[1]));
        m = Pb.receive(in);
        if (Arrays.equals(m.msg(40).bytes(1), want)) { paired.add(Identity.fingerprint(c)); out(s, 41, new Pb().bytes(1, want)); }
        else Pb.send(s.getOutputStream(), new Pb().num(1, 2).num(2, 402).done());
    }
    static void remoteTv(SSLSocket s) throws Exception {
        s.startHandshake(); live = s; InputStream in = s.getInputStream();
        raw(s, 1, new Pb().num(1, 639).msg(2, new Pb().str(1, "Smart TV").str(2, "Acme").num(3, 1)));
        check(Pb.receive(in).msg(1).num(1) == 623, "feature reply");
        raw(s, 2, new Pb()); check(Pb.receive(in).msg(2).num(1) == 623, "active reply");
        raw(s, 40, new Pb().num(1, 1)); raw(s, 50, new Pb().num(6, 100).num(7, 12).num(8, 1));
        raw(s, 20, new Pb().msg(1, new Pb().num(1, 7).str(12, "com.netflix.ninja")).msg(2, new Pb().num(1, 5)));
        raw(s, 22, new Pb().msg(2, new Pb().num(1, 6).str(2, "old").str(6, "Search")));
        raw(s, 8, new Pb().num(1, 41).num(2, 1));
        while (true) { Pb.Msg m = Pb.receive(in);
            if (m.has(9)) tvSaw.add("pong " + m.msg(9).num(1));
            if (m.has(10)) { tvSaw.add("key " + m.msg(10).num(1) + "/" + m.msg(10).num(2)); if (m.msg(10).num(1) == 84) raw(s, 30, new Pb().num(1, 99)); }
            if (m.has(21)) { Pb.Msg b = m.msg(21), e = b.msg(3); tvSaw.add("text " + b.num(1) + "," + b.num(2) + "," + e.num(1) + "," + e.msg(2).num(1) + "," + e.msg(2).str(3)); }
            if (m.has(90)) tvSaw.add("link " + m.msg(90).str(1));
            if (m.has(30)) tvSaw.add("voice " + m.msg(30).num(1));
            if (m.has(31)) tvSaw.add("sound " + m.msg(31).num(1) + "/" + m.msg(31).bytes(2).length);
            if (m.has(32)) tvSaw.add("voice-end " + m.msg(32).num(1)); }
    }
    static int n;
    static void check(boolean ok, String what) { if (!ok) { System.out.println("FAIL " + what); System.exit(1); } System.out.println("ok " + ++n + " " + what); }
    static void expect(BlockingQueue<String> q, String want) throws Exception { String g = q.poll(12, TimeUnit.SECONDS); check(want.equals(g), want + (want.equals(g) ? "" : "  <- got " + g)); }
    /** A refusal can arrive as a clear "no" or as a dropped connection, which is tried once more. */
    static void expectRefused() throws Exception {
        String g; int tries = 0;
        while ("RETRYING".equals(g = app.poll(12, TimeUnit.SECONDS))) tries++;
        check("NEEDS_PAIRING".equals(g) && tries <= 3, "NEEDS_PAIRING");
    }
    static RemoteClient client(Identity me, String pin) {
        return new RemoteClient(Dialer.PLAIN, me, "127.0.0.1", pin, new RemoteClient.Listener() {
            public void onState(RemoteClient.State s) { app.add(s.name()); }
            public void onCertificate(String f) { app.add("cert " + f.length()); }
            public void onDevice(String v, String m, boolean voice) { app.add(v + " " + m + " " + voice); }
            public void onPower(boolean on) { app.add("power " + on); }
            public void onApp(String p) { app.add("app " + p); }
            public void onVolume(int l, int m, boolean mu) { app.add("vol " + l + "/" + m + " " + mu); }
            public void onTextField(String l, String v) { app.add("field " + l + " " + v); }
            public void onVoiceReady(int s) { app.add("speak " + s); }
        });
    }
    static void hello(RemoteClient c, boolean first) throws Exception {
        if (first) expect(app, "cert 64");
        for (String s : new String[]{"Acme Smart TV true", "CONNECTED", "power true", "vol 12/100 true", "app com.netflix.ninja", "field Search old"}) expect(app, s);
        expect(tvSaw, "pong 41");
    }
    public static void main(String[] a) throws Exception {
        String proto = a.length > 0 ? a[0] : "TLSv1.3"; System.out.println("== " + proto);
        tvId = Identity.create("atvremote/acme/acme/tv/Living Room/AA:BB:CC:DD:EE:FF");
        Identity me = Identity.create("appbucket-tv-remote"); me.cert.verify(me.cert.getPublicKey()); me.cert.checkValidity();
        me = Identity.load(me.key.getEncoded(), me.cert.getEncoded());
        Files.write(Paths.get(System.getProperty("java.io.tmpdir"), "me.der"), me.cert.getEncoded());
        serve(listen(6467, false, proto), ProtocolTest::pairTv); serve(listen(6466, true, proto), ProtocolTest::remoteTv);

        if (proto.equals("TLSv1.3") && a.length > 1) { // Stay up as a TV for the emulator test, printing what it sees.
            System.out.println("TV READY");
            new Thread(() -> { while (true) try { System.out.println("CODE " + shown.take()); } catch (InterruptedException e) { return; } }).start();
            while (true) System.out.println("SAW " + tvSaw.take());
        }
        client(me, "").start(); expect(app, "CONNECTING"); expectRefused();
        check(Arrays.equals(Pairing.identify(Dialer.PLAIN, me, "127.0.0.1"), new String[]{"Living Room", "AA:BB:CC:DD:EE:FF"}), "name and MAC from certificate");
        Pairing p = new Pairing(Dialer.PLAIN, me, "127.0.0.1", "My Phone"); expect(tvSaw, "client My Phone");
        String code = shown.poll(5, TimeUnit.SECONDS);
        for (String bad : new String[]{"12", "GGGGGG", (code.startsWith("00") ? "01" : "00") + code.substring(2)})
            try { p.submit(bad); check(false, "wrong code"); } catch (Pairing.WrongCode e) { check(true, "wrong code caught: " + bad); }
        p.submit(code.toLowerCase()); p.close(); check(paired.size() == 1, "paired after typing the code again");

        RemoteClient c = client(me, ""); c.start(); expect(app, "CONNECTING"); hello(c, true);
        c.key(19, RemoteClient.SHORT); expect(tvSaw, "key 19/3");
        c.key(23, RemoteClient.START_LONG); c.key(23, RemoteClient.END_LONG); expect(tvSaw, "key 23/1"); expect(tvSaw, "key 23/2");
        c.text("नमस्ते hi"); expect(tvSaw, "text 7,6,1,9,नमस्ते hi");
        c.open("https://www.youtube.com"); expect(tvSaw, "link https://www.youtube.com");
        c.open("com.sonyliv"); expect(tvSaw, "link market://launch?id=com.sonyliv");
        c.startVoice(); expect(tvSaw, "key 84/3"); expect(app, "speak 99"); expect(tvSaw, "voice 99");
        c.voiceData(99, new byte[8192]); c.endVoice(99); expect(tvSaw, "sound 99/8192"); expect(tvSaw, "voice-end 99");
        c.key(84, 3); expect(tvSaw, "key 84/3"); Thread.sleep(200); check(app.isEmpty() && tvSaw.isEmpty(), "uninvited voice request ignored");

        live.close(); expect(app, "RETRYING"); check(!c.key(3, 3), "keys refused while disconnected");
        expect(app, "RETRYING"); hello(c, false); check(c.key(3, 3), "works again after reconnecting"); expect(tvSaw, "key 3/3");
        c.stop(); expect(app, "STOPPED");

        client(me, "0000").start(); expect(app, "CONNECTING"); expect(app, "NEEDS_PAIRING");
        System.out.println("ALL PASSED"); System.exit(0);
    }
}
