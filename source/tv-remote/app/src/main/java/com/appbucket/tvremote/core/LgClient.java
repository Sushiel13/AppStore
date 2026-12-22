package com.appbucket.tvremote.core;

import com.appbucket.tvremote.core.RemoteClient.State;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Keeps one LG webOS TV connected. Buttons and the pointer go over a second connection, as LG wants it. */
public final class LgClient implements TvClient {
    private static final Map<Integer, String> BUTTONS = new LinkedHashMap<>();
    static {
        Object[] b = {19, "UP", 20, "DOWN", 21, "LEFT", 22, "RIGHT", 23, "ENTER", 4, "BACK", 3, "HOME", 111, "EXIT",
            24, "VOLUMEUP", 25, "VOLUMEDOWN", 164, "MUTE", 166, "CHANNELUP", 167, "CHANNELDOWN", 178, "INPUT_HUB",
            82, "MENU", 86, "STOP", 89, "REWIND", 90, "FASTFORWARD", 130, "RECORD", 172, "GUIDE", 165, "INFO",
            175, "CC", 222, "SAP", 183, "RED", 184, "GREEN", 185, "YELLOW", 186, "BLUE", 187, "RECENT", 229, "LIST",
            255, "ASPECT_RATIO"};
        for (int i = 0; i < b.length; i += 2) BUTTONS.put((Integer) b[i], (String) b[i + 1]);
        for (int n = 0; n < 10; n++) BUTTONS.put(7 + n, "" + n);
    }

    private final Dialer dialer;
    private final Identity me;
    private final String host, key, pinned;
    private final RemoteClient.Listener listener;
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor();
    private final Object lock = new Object();

    private volatile boolean running = true, ready, on = true, playing = true;
    private volatile LgLink link;
    private volatile WebSocket pointer;
    private boolean powerKnown;

    /** @param pinned the certificate from pairing, or "" when the TV only has the plain connection */
    public LgClient(Dialer dialer, Identity me, String host, String key, String pinned, RemoteClient.Listener listener) {
        this.dialer = dialer;
        this.me = me;
        this.host = host;
        this.key = key;
        this.pinned = pinned;
        this.listener = listener;
    }

    @Override public void start() {
        new Thread(this::loop, "lg-reader").start();
        writer.scheduleWithFixedDelay(() -> {
            LgLink l = link;
            if (l != null && ready) try { l.ws.ping(); } catch (IOException e) { l.close(); }
        }, 7, 7, TimeUnit.SECONDS);
    }

    @Override public void stop() {
        running = false;
        ready = false;
        retryNow();
        write(this::closeAll); // Not here: closing can use the network.
        writer.shutdown();
    }

    @Override public void retryNow() {
        synchronized (lock) { lock.notifyAll(); }
    }

    private void closeAll() {
        LgLink l = link;
        WebSocket p = pointer;
        if (p != null) p.close();
        if (l != null) l.close();
    }

    private void loop() {
        int failures = 0, refusals = 0;
        while (running) {
            listener.onState(failures == 0 ? State.CONNECTING : State.RETRYING);
            try (LgLink l = LgLink.open(dialer, me, host, pinned)) {
                link = l;
                if (!running) break;
                Object r = l.register(key, "PROMPT");
                String type = Json.str(r, "type");
                if (type.equals("response")) { // It is asking its owner again, so it has forgotten this phone.
                    fail();
                    return;
                }
                if (!type.equals("registered")) {
                    // Also happens while the TV is starting up, so only a few in a row count.
                    if (++refusals >= 5) { fail(); return; }
                    throw new IOException("not registered");
                }
                refusals = 0;
                powerKnown = false;
                on = true;
                l.ws.timeout(20000); // Our pings keep answers coming.
                l.request("pointer", "com.webos.service.networkinput/getPointerInputSocket", Json.obj());
                while (running) {
                    handle(l, l.receive());
                    if (ready) failures = 0;
                }
            } catch (LgLink.Stranger e) {
                fail();
                return;
            } catch (Exception e) {
                // Network trouble or switched off: try again below.
            } finally {
                ready = false;
                WebSocket p = pointer;
                if (p != null) p.close();
                pointer = null;
                link = null;
            }
            if (!running) break;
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

    private void handle(LgLink l, Object m) throws Exception {
        String id = Json.str(m, "id");
        Object p = Json.at(m, "payload");
        boolean error = Json.str(m, "type").equals("error");
        if (id.equals("pointer")) {
            String address = Json.str(p, "socketPath");
            if (error || address.isEmpty()) throw new IOException("no pointer connection");
            WebSocket w = l.pointer(dialer, me, host, address);
            w.timeout(0);
            pointer = w;
            Thread t = new Thread(() -> {
                try { while (true) w.receive(); } catch (IOException e) { l.close(); } // The main loop reconnects.
            }, "lg-pointer");
            t.setDaemon(true);
            t.start();
            l.subscribe("power", "com.webos.service.tvpower/power/getPowerState");
            l.subscribe("app", "com.webos.applicationManager/getForegroundAppInfo");
            l.subscribe("volume", "audio/getVolume");
            l.subscribe("media", "com.webos.media/getForegroundAppInfo");
            l.subscribe("keyboard", "com.webos.service.ime/registerRemoteKeyboard");
            l.request("apps", "com.webos.applicationManager/listLaunchPoints", Json.obj());
            l.request("network", "com.webos.service.connectionmanager/getinfo", Json.obj());
            ready = true;
            listener.onState(State.CONNECTED);
            listener.onDevice("LG", l.name.replaceFirst("^LG ", ""), false);
            listener.onPower(true);
        } else if (error || p == null) {
            return; // An older TV without this feature.
        } else if (id.equals("power")) {
            String s = Json.str(p, "state"), doing = Json.str(p, "processing").toLowerCase(java.util.Locale.US);
            if (s.isEmpty()) return;
            powerKnown = true;
            power(!s.equals("Power Off") && !s.equals("Suspend") && !s.equals("Active Standby")
                    && !doing.contains("power off") && !doing.contains("active standby") && !doing.contains("suspend"));
        } else if (id.equals("app")) {
            String app = Json.str(p, "appId");
            listener.onApp(app);
            if (!powerKnown) power(!app.isEmpty()); // The only sign on older TVs.
        } else if (id.equals("volume")) {
            Object v = Json.at(p, "volumeStatus") != null ? Json.at(p, "volumeStatus") : p;
            int level = Json.num(v, -1, "volume");
            boolean muted = Boolean.TRUE.equals(Json.at(v, "muteStatus")) || Boolean.TRUE.equals(Json.at(v, "muted"))
                    || Boolean.TRUE.equals(Json.at(v, "mute"));
            listener.onVolume(Math.max(level, 0), level < 0 ? 0 : Json.num(v, 100, "maxVolume"), muted);
        } else if (id.equals("media")) {
            for (Object a : Json.list(p, "foregroundAppInfo")) {
                String s = Json.str(a, "playState");
                if (!s.isEmpty()) playing = s.equals("playing");
            }
        } else if (id.equals("keyboard")) {
            if (Boolean.TRUE.equals(Json.at(p, "currentWidget", "focus"))) listener.onTextField("", "");
        } else if (id.equals("apps")) {
            Map<String, String> apps = new LinkedHashMap<>();
            for (Object a : Json.list(p, "launchPoints")) {
                String app = Json.str(a, "id"), title = Json.str(a, "title");
                if (!app.isEmpty() && !title.isEmpty()) apps.put(app, title);
            }
            listener.onApps(apps);
        } else if (id.equals("network")) {
            String wired = Json.str(p, "wiredInfo", "macAddress"), wifi = Json.str(p, "wifiInfo", "macAddress");
            listener.onMac(wired.isEmpty() || wifi.isEmpty() ? wired + wifi : wired + "," + wifi);
        }
    }

    private void power(boolean now) {
        on = now;
        listener.onPower(now);
    }

    private interface Write { void run() throws IOException; }

    private void write(Write w) {
        try {
            writer.execute(() -> {
                try { w.run(); } catch (IOException e) { closeAll(); }
            });
        } catch (RejectedExecutionException ignored) { }
    }

    private boolean ask(String uri, Object payload) {
        LgLink l = link;
        if (!ready || l == null) return false;
        write(() -> l.request("do", uri, payload));
        return true;
    }

    private boolean point(String message) {
        WebSocket p = pointer;
        if (!ready || p == null) return false;
        write(() -> p.send(message));
        return true;
    }

    @Override public boolean key(int code, int direction) {
        if (!ready || code == 26 && !on) return false;
        if (direction == RemoteClient.END_LONG) return true; // LG has no long press over Wi-Fi: one press is one press.
        switch (code) {
            case 26: return ask("system/turnOff", Json.obj());
            case 176: return open("com.palm.app.settings");
            case 170: return open("com.webos.app.livetv");
            case 243: case 244: case 245: case 246:
                return ask("tv/switchInput", Json.obj("inputId", "HDMI_" + (code - 242)));
            case 66: return ask("com.webos.service.ime/sendEnterKey", Json.obj());
            case 67: return ask("com.webos.service.ime/deleteCharacters", Json.obj("count", 1));
            case 62: return text(" ");
            case 85:
                playing = !playing;
                return point("type:button\nname:" + (playing ? "PLAY" : "PAUSE") + "\n\n");
            default:
                String b = BUTTONS.get(code);
                return b != null && point("type:button\nname:" + b + "\n\n");
        }
    }

    @Override public boolean text(String text) {
        return !text.isEmpty() && ask("com.webos.service.ime/insertText", Json.obj("text", text, "replace", 0));
    }

    @Override public boolean open(String app) {
        return ask("system.launcher/launch", Json.obj("id", app));
    }

    /** Moves the TV's own pointer, like waving LG's Magic Remote. */
    public void move(int dx, int dy) { point("type:move\ndx:" + dx + "\ndy:" + dy + "\ndown:0\n\n"); }

    public void click() { point("type:click\n\n"); }

    public void scroll(int dy) { point("type:scroll\ndx:0\ndy:" + dy + "\n\n"); }
}
