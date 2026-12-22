package com.appbucket.tvremote.core;

import java.io.Closeable;
import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import javax.net.ssl.SSLSocket;

/** A connection to an LG webOS TV, and the greeting that comes before anything else. */
final class LgLink implements Closeable {
    /** The TV isn't the one this phone was paired with. */
    static final class Stranger extends IOException { }

    static final int SECURE = 3001, PLAIN = 3000;

    // Published by LG in its Connect SDK for remote apps. The TV checks it as a whole, name included.
    private static final String SIGNATURE = "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNp"
            + "Z25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwXVvE2OOSpDZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDz"
            + "NhMBWRyaMOv5zWSrthlf7G128qvIlpMT0YNY+n/FaOHE73uLrS/g7swl3/qH/BGFG2Hu4RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgv"
            + "I4BNrFUKsjkcu+WD4OO2A27Pq1n50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJYrsW0HPlpuAx/ECMeIZYDh6RMqaFM2DXzdKX9NmmyqzJ"
            + "3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQojoa7NQnAtw==";
    private static final List<Object> SIGNED_PERMISSIONS = Arrays.asList("TEST_SECURE", "CONTROL_INPUT_TEXT",
            "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS", "READ_LGE_SDX", "READ_NOTIFICATIONS", "SEARCH",
            "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER", "READ_CURRENT_CHANNEL", "READ_RUNNING_APPS",
            "READ_UPDATE_INFO", "UPDATE_FROM_REMOTE_APP", "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME");
    /** What this remote really uses. */
    private static final List<Object> PERMISSIONS = Arrays.asList("LAUNCH", "CONTROL_AUDIO", "CONTROL_DISPLAY",
            "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK",
            "CONTROL_INPUT_TV", "CONTROL_POWER", "CONTROL_TV_SCREEN", "READ_APP_STATUS", "READ_INPUT_DEVICE_LIST",
            "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_POWER_STATE", "CONTROL_INPUT_TEXT",
            "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS");

    final WebSocket ws;
    /** The TV's certificate, or "" on the unencrypted connection of old TVs. */
    final String fingerprint;
    /** "LG" and the model, like "LG OLED55C1". */
    String name = "LG TV";
    String id = "";

    private LgLink(WebSocket ws, String fingerprint) {
        this.ws = ws;
        this.fingerprint = fingerprint;
    }

    /** @param pinned the certificate seen when pairing, or "" when there is none to compare */
    static LgLink open(Dialer d, Identity me, String host, String pinned) throws IOException, GeneralSecurityException {
        LgLink link;
        try {
            link = secure(d, me, host, SECURE, "/", pinned);
        } catch (Stranger e) {
            throw e;
        } catch (IOException e) {
            // TVs from about 2014 to 2016 may only have the plain port. Never step down from a secure pairing.
            if (!pinned.isEmpty()) throw e;
            link = new LgLink(plain(d, host, PLAIN, "/"), "");
        }
        try {
            link.greet();
            return link;
        } catch (IOException | RuntimeException e) {
            link.close();
            throw e;
        }
    }

    private static LgLink secure(Dialer d, Identity me, String host, int port, String path, String pinned)
            throws IOException, GeneralSecurityException {
        SSLSocket s = Dialer.tls(d, me, host, port);
        String fp;
        try {
            fp = Identity.fingerprint(Dialer.peer(s));
            if (!pinned.isEmpty() && !pinned.equals(fp)) throw new Stranger();
        } catch (IOException | GeneralSecurityException e) {
            s.close();
            throw e;
        }
        return new LgLink(new WebSocket(s, host, port, path), fp);
    }

    private static WebSocket plain(Dialer d, String host, int port, String path) throws IOException {
        Socket s = d.open(host, port, 5000);
        s.setTcpNoDelay(true);
        s.setSoTimeout(10000);
        return new WebSocket(s, host, port, path);
    }

    /** Opens the second connection, for buttons and the pointer, at the address the TV gave. */
    WebSocket pointer(Dialer d, Identity me, String host, String address) throws IOException, GeneralSecurityException {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(wss?)://[^/:]+(?::(\\d+))?(/[^\\s]*)").matcher(address);
        if (!m.matches()) throw new IOException("bad pointer address");
        boolean secure = m.group(1).equals("wss");
        int port = m.group(2) != null ? Integer.parseInt(m.group(2)) : secure ? SECURE : PLAIN;
        // Always our own host, so that no answer can send the remote somewhere else.
        return secure ? secure(d, me, host, port, m.group(3), fingerprint).ws : plain(d, host, port, m.group(3));
    }

    private void greet() throws IOException {
        send(Json.obj("id", "hello", "type", "hello", "payload", Json.obj()));
        Object hello = receive();
        if (!Json.str(hello, "type").equals("hello")) throw new IOException("not an LG TV");
        id = Json.str(hello, "payload", "deviceUUID");
        // Newer TVs give the model only before registering, and some old ones only after.
        request("model", "system/getSystemInfo", Json.obj());
        String model = Json.str(receive(), "payload", "modelName");
        if (!model.isEmpty()) name = "LG " + model;
    }

    /**
     * Asks to be let in. The answer is "registered", or a "response" when the TV is asking its owner.
     * New firmware turns the signed form down and old firmware needs it, so both are tried.
     */
    Object register(String key, String pairingType) throws IOException {
        send(registration(true, key, pairingType));
        Object r = receive();
        if (!Json.str(r, "type").equals("error")) return r;
        send(registration(false, key, pairingType));
        return receive();
    }

    private static Map<String, Object> registration(boolean signed, String key, String pairingType) {
        Map<String, Object> manifest = Json.obj("appVersion", "1.1", "manifestVersion", 1, "permissions", PERMISSIONS);
        if (signed) {
            manifest.put("signatures", new ArrayList<Object>(Arrays.asList(
                    Json.obj("signature", SIGNATURE, "signatureVersion", 1))));
            manifest.put("signed", Json.obj("appId", "com.lge.test", "created", "20140509",
                    "localizedAppNames", Json.obj("", "LG Remote App", "ko-KR", "리모컨 앱", "zxx-XX", "ЛГ Rэмotэ AПП"),
                    "localizedVendorNames", Json.obj("", "LG Electronics"), "permissions", SIGNED_PERMISSIONS,
                    "serial", "2f930e2d2cfe083771f68e4fe7bb07", "vendorId", "com.lge"));
        } else {
            manifest.put("permissions", new ArrayList<Object>(new TreeSet<>(PERMISSIONS)));
        }
        Map<String, Object> payload = Json.obj("forcePairing", false, "pairingType", pairingType, "manifest", manifest);
        if (!key.isEmpty()) payload.put("client-key", key);
        return Json.obj("type", "register", "id", "register", "payload", payload);
    }

    void request(String id, String uri, Object payload) throws IOException {
        send(Json.obj("id", id, "type", "request", "uri", "ssap://" + uri, "payload", payload));
    }

    void subscribe(String id, String uri) throws IOException {
        send(Json.obj("id", id, "type", "subscribe", "uri", "ssap://" + uri, "payload", Json.obj("subscribe", true)));
    }

    void send(Object message) throws IOException {
        ws.send(Json.write(message));
    }

    Object receive() throws IOException {
        return Json.parse(ws.receive());
    }

    @Override public void close() {
        ws.close();
    }
}
