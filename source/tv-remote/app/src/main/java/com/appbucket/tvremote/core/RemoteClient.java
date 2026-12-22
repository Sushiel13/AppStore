package com.appbucket.tvremote.core;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/** Keeps one TV connected and sends it key presses, text, app links and voice. */
public final class RemoteClient implements TvClient {
    public static final int PORT = 6466;
    public static final int SHORT = 3, START_LONG = 1, END_LONG = 2;
    public static final int KEY_SEARCH = 84;

    private static final int CONFIGURE = 1, SET_ACTIVE = 2, ERROR = 3, PING = 8, PONG = 9, KEY = 10, IME_KEY = 20,
            IME_BATCH = 21, IME_SHOW = 22, VOICE_BEGIN = 30, VOICE_DATA = 31, VOICE_END = 32, START = 40,
            VOLUME = 50, APP_LINK = 90;
    private static final int F_PING = 1, F_KEY = 2, F_IME = 4, F_VOICE = 8, F_POWER = 32, F_VOLUME = 64, F_LINK = 512;

    public enum State { CONNECTING, CONNECTED, RETRYING, NEEDS_PAIRING, STOPPED }

    /** Called from background threads. */
    public interface Listener {
        void onState(State state);
        void onCertificate(String fingerprint);
        void onDevice(String vendor, String model, boolean voice);
        void onPower(boolean on);
        void onApp(String packageName);
        void onVolume(int level, int max, boolean muted);
        void onTextField(String label, String value);
        void onVoiceReady(int session);
        /** The TV's own apps, id to title. Only LG TVs tell. */
        default void onApps(java.util.Map<String, String> apps) { }
        /** For waking the TV later; two addresses are separated by a comma. */
        default void onMac(String mac) { }
    }

    private final Dialer dialer;
    private final Identity me;
    private final String host;
    private final Listener listener;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Object lock = new Object();

    private volatile String pinned;
    private volatile boolean running = true;
    private volatile SSLSocket socket;
    private volatile boolean ready;
    private volatile int features = F_PING | F_KEY | F_IME | F_VOICE | F_POWER | F_VOLUME | F_LINK;
    private volatile int imeCounter, fieldCounter;
    private volatile boolean voiceWanted;

    /** @param pinned the TV certificate seen before, or "" to accept and report the first one */
    public RemoteClient(Dialer dialer, Identity me, String host, String pinned, Listener listener) {
        this.dialer = dialer;
        this.me = me;
        this.host = host;
        this.pinned = pinned;
        this.listener = listener;
    }

    @Override public void start() {
        new Thread(this::loop, "tv-reader").start();
    }

    /** Stops for good. Make a new client to connect again. */
    @Override public void stop() {
        running = false;
        ready = false;
        synchronized (lock) { lock.notifyAll(); }
        // Closing can write to the network, which Android doesn't allow on the main thread.
        try { writer.execute(this::closeSocket); } catch (RejectedExecutionException ignored) { }
        writer.shutdown();
    }

    /** Skips the wait before the next try. */
    @Override public void retryNow() {
        synchronized (lock) { lock.notifyAll(); }
    }

    public boolean isReady() { return ready; }

    private void closeSocket() {
        SSLSocket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
    }

    private void loop() {
        int failures = 0;
        int hangUps = 0; // times in a row the TV answered and then hung up without a word
        while (running) {
            listener.onState(failures == 0 ? State.CONNECTING : State.RETRYING);
            boolean gotMessage = false;
            boolean[] answered = {false};
            Dialer noting = (h, p, t) -> {
                java.net.Socket raw = dialer.open(h, p, t);
                answered[0] = true;
                return raw;
            };
            try (SSLSocket s = Dialer.tls(noting, me, host, PORT)) {
                socket = s;
                if (!running) break;
                String fp = Identity.fingerprint(Dialer.peer(s));
                if (pinned.isEmpty()) {
                    // Remembered only once the TV has let us in (below).
                } else if (!pinned.equals(fp)) {
                    fail();
                    return;
                }
                s.setSoTimeout(20000); // The TV pings every 5 seconds.
                features = F_PING | F_KEY | F_IME | F_VOICE | F_POWER | F_VOLUME | F_LINK;
                while (running) {
                    Pb.Msg m = Pb.receive(s.getInputStream());
                    if (!gotMessage && pinned.isEmpty()) {
                        pinned = fp;
                        listener.onCertificate(fp);
                    }
                    gotMessage = true;
                    handle(m);
                    if (ready) failures = 0;
                }
            } catch (SSLException e) {
                if (running && !gotMessage && isRefusal(e)) {
                    fail();
                    return;
                }
                if (!gotMessage && answered[0]) hangUps++;
            } catch (SocketTimeoutException e) {
                // Too slow, not a refusal: try again below.
            } catch (Exception e) {
                // Often network trouble, but a refusal can look the same when the TV hangs up quickly.
                if (!gotMessage && answered[0]) hangUps++;
            } finally {
                ready = false;
                voiceWanted = false;
                socket = null;
            }
            if (!running) break;
            if (gotMessage) hangUps = 0;
            // A TV that knew us before gets more patience, as it may just be starting up.
            if (hangUps >= (pinned.isEmpty() ? 2 : 5)) {
                fail();
                return;
            }
            failures++;
            listener.onState(State.RETRYING);
            synchronized (lock) {
                try { if (running) lock.wait(Math.min(500L << Math.min(failures, 4), 8000)); }
                catch (InterruptedException e) { break; }
            }
        }
        listener.onState(State.STOPPED);
    }

    private void fail() {
        running = false;
        writer.shutdown();
        listener.onState(State.NEEDS_PAIRING);
    }

    /** True when the TV turned our certificate down, false when the network dropped. */
    static boolean isRefusal(SSLException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) return false;
            String m = String.valueOf(t.getMessage()).toLowerCase(java.util.Locale.US);
            if (m.contains("reset") || m.contains("i/o error") || m.contains("broken pipe")
                    || m.contains("timed out") || m.contains("closed")) return false;
        }
        return true;
    }

    private void handle(Pb.Msg m) throws IOException {
        if (m.has(PING)) {
            send(new Pb().msg(PONG, new Pb().num(1, m.msg(PING).num(1))));
        } else if (m.has(CONFIGURE)) {
            Pb.Msg c = m.msg(CONFIGURE);
            Pb.Msg d = c.msg(2);
            features &= c.num(1);
            listener.onDevice(d.str(2), d.str(1), (features & F_VOICE) != 0);
            send(new Pb().msg(CONFIGURE, new Pb().num(1, features).msg(2, new Pb()
                    .num(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0"))));
        } else if (m.has(SET_ACTIVE)) {
            send(new Pb().msg(SET_ACTIVE, new Pb().num(1, features)));
        } else if (m.has(START)) {
            boolean first = !ready;
            ready = true;
            if (first) listener.onState(State.CONNECTED);
            listener.onPower(m.msg(START).num(1) != 0);
        } else if (m.has(VOLUME)) {
            Pb.Msg v = m.msg(VOLUME);
            listener.onVolume(v.num(7), v.num(6), v.num(8) != 0);
        } else if (m.has(IME_KEY)) {
            Pb.Msg app = m.msg(IME_KEY).msg(1);
            imeCounter = app.num(1);
            fieldCounter = m.msg(IME_KEY).msg(2).num(1);
            listener.onApp(app.str(12));
        } else if (m.has(IME_SHOW)) {
            Pb.Msg f = m.msg(IME_SHOW).msg(2);
            if (m.msg(IME_SHOW).has(2)) fieldCounter = f.num(1);
            listener.onTextField(f.str(6), f.str(2));
        } else if (m.has(IME_BATCH)) {
            Pb.Msg b = m.msg(IME_BATCH);
            if (imeCounter == 0) imeCounter = b.num(1);
            if (fieldCounter == 0) fieldCounter = b.num(2);
        } else if (m.has(VOICE_BEGIN)) {
            if (!voiceWanted) return;
            voiceWanted = false;
            int session = m.msg(VOICE_BEGIN).num(1);
            send(new Pb().msg(VOICE_BEGIN, new Pb().num(1, session)));
            listener.onVoiceReady(session);
        }
    }

    private void send(Pb message) {
        byte[] data = message.done();
        SSLSocket s = socket;
        if (s == null) return;
        try {
            writer.execute(() -> {
                try {
                    Pb.send(s.getOutputStream(), data);
                } catch (IOException e) {
                    try { s.close(); } catch (IOException ignored) { } // The reader notices and reconnects.
                }
            });
        } catch (RejectedExecutionException ignored) { }
    }

    @Override public boolean key(int code, int direction) {
        if (!ready) return false;
        send(new Pb().msg(KEY, new Pb().num(1, code).num(2, direction)));
        return true;
    }

    /** Types text into the field that is open on the TV. */
    @Override public boolean text(String text) {
        if (!ready || text.isEmpty()) return false;
        Pb field = new Pb().num(1, text.length()).num(2, text.length()).str(3, text);
        send(new Pb().msg(IME_BATCH, new Pb().num(1, imeCounter).num(2, fieldCounter)
                .msg(3, new Pb().num(1, 1).msg(2, field))));
        return true;
    }

    /** Opens an app by link ("https://www.youtube.com") or by package name ("com.netflix.ninja"). */
    @Override public boolean open(String linkOrPackage) {
        if (!ready) return false;
        String link = linkOrPackage.contains(":") ? linkOrPackage : "market://launch?id=" + linkOrPackage;
        send(new Pb().msg(APP_LINK, new Pb().str(1, link)));
        return true;
    }

    /** Asks the TV to listen. {@link Listener#onVoiceReady} follows when it is ready for sound. */
    public boolean startVoice() {
        if (!ready || (features & F_VOICE) == 0) return false;
        voiceWanted = true;
        return key(KEY_SEARCH, SHORT);
    }

    /** Sends 16-bit mono 8 kHz sound. TVs want pieces of 8 to 20 KB. */
    public void voiceData(int session, byte[] pcm) {
        send(new Pb().msg(VOICE_DATA, new Pb().num(1, session).bytes(2, pcm)));
    }

    public void endVoice(int session) {
        send(new Pb().msg(VOICE_END, new Pb().num(1, session)));
    }
}
