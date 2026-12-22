import com.appbucket.tvremote.core.*;
import com.appbucket.tvremote.core.Identity;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Runs the real LG code against fake_lg.py: java -cp classes LgTest */
public class LgTest {
    static final BlockingQueue<String> tv = new LinkedBlockingQueue<>(), app = new LinkedBlockingQueue<>();
    static Process p; static PrintStream cmd; static int n; static Identity me;
    static void fake(String... args) throws Exception {
        if (p != null) { p.destroyForcibly().waitFor(); Thread.sleep(300); }
        tv.clear(); app.clear();
        List<String> c = new ArrayList<>(List.of("python3", "tests/fake_lg.py")); c.addAll(List.of(args));
        p = new ProcessBuilder(c).redirectErrorStream(true).start(); cmd = new PrintStream(p.getOutputStream(), true);
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        Thread t = new Thread(() -> { try { for (String s; (s = r.readLine()) != null; ) tv.add(s.trim()); } catch (IOException e) { } }); t.setDaemon(true); t.start();
        expect(tv, "LG READY"); System.out.println("== fake LG TV " + String.join(" ", args));
    }
    static void check(boolean ok, String what) { if (!ok) { System.out.println("FAIL " + what + " tv=" + tv + " app=" + app); p.destroyForcibly(); System.exit(1); } System.out.println("ok " + ++n + " " + what); }
    static void expect(BlockingQueue<String> q, String want) throws Exception { String g = q.poll(12, TimeUnit.SECONDS); check(want.equals(g), want + (want.equals(g) ? "" : "  <- got " + g)); }
    /** Waits for one event, whatever arrives around it. */
    static void eventually(BlockingQueue<String> q, String want) throws Exception { long end = System.currentTimeMillis() + 15000; String g; List<String> other = new ArrayList<>();
        while (System.currentTimeMillis() < end) if ((g = q.poll(1, TimeUnit.SECONDS)) != null) { if (g.equals(want)) { check(true, want); q.addAll(other); return; } other.add(g); } check(false, want + " never came, only " + other); }
    static LgClient client(String key, String cert) {
        LgClient c = new LgClient(Dialer.PLAIN, me, "127.0.0.1", key, cert, new RemoteClient.Listener() {
            public void onState(RemoteClient.State s) { app.add(s.name()); } public void onCertificate(String f) { }
            public void onDevice(String v, String m, boolean voice) { app.add(v + " " + m + " " + voice); } public void onPower(boolean on) { app.add("power " + on); }
            public void onApp(String a) { app.add("app " + a); } public void onVolume(int l, int m, boolean mu) { app.add("vol " + l + "/" + m + " " + mu); }
            public void onTextField(String l, String v) { app.add("field"); } public void onVoiceReady(int s) { }
            public void onApps(Map<String, String> a) { app.add("apps " + a.size() + " " + a.get("in.hot")); } public void onMac(String m) { app.add("mac " + m); }
        }); c.start(); return c;
    }
    static void hello() throws Exception { for (String s : new String[]{"CONNECTED", "LG OLED55C1 false", "app youtube.leanback.v4", "vol 9/100 false", "apps 93 JioHotstar \"हिंदी\" \uD83C\uDFAC", "mac 11:22:33:44:55:66,AA:BB:CC:DD:EE:FF"}) eventually(app, s); eventually(tv, "POINTER open"); }
    static void pressed(LgClient c, int code, String want) throws Exception { check(c.key(code, 3), "key " + code); expect(tv, want); }

    public static void main(String[] x) throws Exception {
        me = Identity.create("appbucket-tv-remote");
        fake();
        check(Arrays.equals(LgPairing.identify(Dialer.PLAIN, me, "127.0.0.1"), new String[]{"LG OLED55C1", "uuid-lg-1"}), "name without asking on the TV"); check(tv.isEmpty(), "TV showed nothing");
        cmd.println("no"); Thread.sleep(200); LgPairing q = new LgPairing(Dialer.PLAIN, me, "127.0.0.1", false); expect(tv, "ASKING PROMPT");
        try { q.await(); check(false, "refusal"); } catch (LgPairing.Refused e) { check(true, "owner said no"); } q.close();
        q = new LgPairing(Dialer.PLAIN, me, "127.0.0.1", true); expect(tv, "ASKING PIN 24681357"); q.submit("1111"); check(!q.await(), "wrong PIN can be typed again"); q.submit("24681357"); check(q.await() && q.key.equals("k3y-from-tv") && q.certificate.length() == 64, "paired by PIN"); String cert = q.certificate; q.close();
        LgClient c = client(q.key, cert); hello();
        String[] b = {"19 UP", "20 DOWN", "21 LEFT", "22 RIGHT", "23 ENTER", "4 BACK", "3 HOME", "111 EXIT", "24 VOLUMEUP", "25 VOLUMEDOWN", "164 MUTE", "166 CHANNELUP", "167 CHANNELDOWN", "178 INPUT_HUB", "82 MENU", "7 0", "16 9", "183 RED", "172 GUIDE", "85 PAUSE", "85 PLAY"};
        for (String s : b) pressed(c, Integer.parseInt(s.split(" ")[0]), "PTR type:button name:" + s.split(" ")[1]);
        c.key(23, 1); c.key(23, 2); expect(tv, "PTR type:button name:ENTER");
        c.move(12, -7); expect(tv, "PTR type:move dx:12 dy:-7 down:0"); c.click(); expect(tv, "PTR type:click"); c.scroll(-3); expect(tv, "PTR type:scroll dx:0 dy:-3");
        pressed(c, 244, "DO tv/switchInput {\"inputId\": \"HDMI_2\"}"); pressed(c, 176, "DO system.launcher/launch {\"id\": \"com.palm.app.settings\"}");
        app.clear(); c.open("netflix"); expect(tv, "DO system.launcher/launch {\"id\": \"netflix\"}"); eventually(app, "app netflix"); eventually(app, "field");
        c.text("नई \"मूवी\""); expect(tv, "DO com.webos.service.ime/insertText {\"text\": \"नई \\\"मूवी\\\"\", \"replace\": 0}"); pressed(c, 67, "DO com.webos.service.ime/deleteCharacters {\"count\": 1}"); pressed(c, 66, "DO com.webos.service.ime/sendEnterKey {}");
        check(!c.key(9999, 3), "unknown key is refused");
        app.clear(); cmd.println("drop"); expect(app, "RETRYING"); hello(); Thread.sleep(8000); pressed(c, 19, "PTR type:button name:UP");
        app.clear(); pressed(c, 26, "DO system/turnOff {}"); eventually(app, "power false"); check(!c.key(26, 3), "power on is left to Wake-on-LAN");
        app.clear(); cmd.println("forget"); eventually(app, "NEEDS_PAIRING");
        app.clear(); client("k3y-from-tv", "00"); expect(app, "CONNECTING"); expect(app, "NEEDS_PAIRING"); tv.clear();

        fake("--new"); q = new LgPairing(Dialer.PLAIN, me, "127.0.0.1", false); expect(tv, "REFUSED signed"); expect(tv, "ASKING PROMPT"); check(q.await(), "allowed on the TV"); q.close();
        c = client(q.key, q.certificate); hello(); tv.clear(); pressed(c, 3, "PTR type:button name:HOME"); c.stop(); eventually(app, "STOPPED");
        fake("--plain"); q = new LgPairing(Dialer.PLAIN, me, "127.0.0.1", false); check(q.await() && q.certificate.isEmpty(), "old TV without encryption"); q.close();
        c = client(q.key, ""); hello(); tv.clear(); pressed(c, 3, "PTR type:button name:HOME"); app.clear(); c.stop(); eventually(app, "STOPPED");
        client(q.key, cert); expect(app, "CONNECTING"); expect(app, "RETRYING"); check(true, "never steps down from encrypted to plain");
        p.destroyForcibly(); System.out.println("ALL PASSED LG"); System.exit(0);
    }
}
