package com.appbucket.tvremote;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import com.appbucket.tvremote.core.Dialer;
import com.appbucket.tvremote.core.Identity;
import com.appbucket.tvremote.core.LgClient;
import com.appbucket.tvremote.core.LgPairing;
import com.appbucket.tvremote.core.Pairing;
import com.appbucket.tvremote.core.RemoteClient;
import com.appbucket.tvremote.core.TvClient;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Shows the remote (assets/index.html) and connects its buttons to the TV. */
public final class MainActivity extends Activity {
    private static final int ASK_MIC = 1;
    private static final long LINGER_MS = 30000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private WebView web;
    private Dialer dialer;
    private Finder finder;
    private volatile Identity me;

    private TvClient client;
    private int clientNo;
    private JSONArray tvs = new JSONArray();
    private String currentHost = "";
    private boolean volumeKeys = true;
    private boolean pageReady;
    private boolean connected;

    private Pairing pairing;
    private LgPairing lgPairing;
    private int pairingNo;
    private boolean speaking;
    private Voice voice;

    private boolean searchedOnWifi = true;
    private final ConnectivityManager.NetworkCallback wifiBack = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) {
            main.post(() -> {
                if (client != null && !connected) client.retryNow();
                if (!searchedOnWifi) tell("wifi");
            });
        }
    };

    private final Runnable disconnect = () -> {
        drop();
        finder.stop();
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("remote", MODE_PRIVATE);
        dialer = Net.dialer(this);
        try { tvs = new JSONArray(prefs.getString("tvs", "[]")); } catch (JSONException ignored) { }
        currentHost = prefs.getString("current", "");
        volumeKeys = prefs.getBoolean("volumeKeys", true);
        finder = new Finder(this, new Finder.Found() {
            @Override public void tv(String host, String name, String service, String mac, String kind) {
                foundTv(host, name, service, mac, kind);
            }
            @Override public void finished() { tell("scanDone", "wifi", onHomeNetwork()); }
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF16181D);
        web = new WebView(this);
        web.setBackgroundColor(0xFF16181D);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setTextZoom(100); // The keys have a fixed size, like a real remote.
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "TV");
        root.addView(web);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, in) -> {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onStart() {
        super.onStart();
        main.removeCallbacks(disconnect);
        ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).registerNetworkCallback(
                new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), wifiBack);
        if (pageReady) {
            if (client == null) connect();
            else client.retryNow();
        }
    }

    @Override protected void onStop() {
        super.onStop();
        ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(wifiBack);
        stopVoice();
        tell("pause");
        // Stay connected for a moment, so a quick look at another app doesn't interrupt anything.
        main.postDelayed(disconnect, LINGER_MS);
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        disconnect.run();
        closePairing();
        work.shutdown();
        web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("goBack()", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (volumeKeys && connected && (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && client != null) client.key(k, RemoteClient.SHORT);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == ASK_MIC) {
            boolean ok = r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED;
            tell("mic", "ok", ok);
        }
    }

    // ---- Talking to the page -------------------------------------------------------------

    private void tell(String type, Object... pairs) {
        try {
            JSONObject o = new JSONObject().put("t", type);
            for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
            String js = "onTv(" + o.toString().replace("\u2028", " ").replace("\u2029", " ") + ")";
            main.post(() -> { if (pageReady && !isDestroyed()) web.evaluateJavascript(js, null); });
        } catch (JSONException ignored) { }
    }

    private void tellTvs() { tell("tvs", "tvs", tvs, "current", currentHost); }

    /** What the page can ask for. These arrive on a WebView thread, so each hops to the main one. */
    private final class Bridge {
        @JavascriptInterface public void ready() {
            main.post(() -> {
                pageReady = true;
                tell("init", "tvs", tvs, "current", currentHost, "volumeKeys", volumeKeys,
                        "buzz", prefs.getBoolean("buzz", true), "pad", prefs.getBoolean("pad", false),
                        "apps", prefs.getString("apps", ""), "version", version());
                connect();
            });
        }
        @JavascriptInterface public void key(int code, int direction) {
            main.post(() -> {
                // An LG TV can stay connected while it is off; then Power has to wake it.
                if (client != null && !client.key(code, direction) && connected && code == KeyEvent.KEYCODE_POWER) wakeTv();
            });
        }
        @JavascriptInterface public void text(String s) {
            main.post(() -> { if (client != null) client.text(s); });
        }
        @JavascriptInterface public void open(String link) {
            main.post(() -> { if (client != null) client.open(link); });
        }
        /** The pointer of LG TVs. */
        @JavascriptInterface public void move(int dx, int dy) {
            main.post(() -> { if (client instanceof LgClient) ((LgClient) client).move(dx, dy); });
        }
        @JavascriptInterface public void click() {
            main.post(() -> { if (client instanceof LgClient) ((LgClient) client).click(); });
        }
        @JavascriptInterface public void scroll(int dy) {
            main.post(() -> { if (client instanceof LgClient) ((LgClient) client).scroll(dy); });
        }
        @JavascriptInterface public void buzz() {
            main.post(() -> web.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP));
        }
        @JavascriptInterface public void save(String name, String value) {
            main.post(() -> {
                if ("apps".equals(name)) prefs.edit().putString("apps", value).apply();
                else if ("volumeKeys".equals(name) || "buzz".equals(name) || "pad".equals(name)) {
                    prefs.edit().putBoolean(name, "true".equals(value)).apply();
                    if ("volumeKeys".equals(name)) volumeKeys = "true".equals(value);
                }
            });
        }
        @JavascriptInterface public void scan() {
            main.post(() -> withIdentity(() -> {
                searchedOnWifi = Net.lan(MainActivity.this) != null;
                finder.start(me);
            }));
        }
        @JavascriptInterface public void stopScan() { main.post(() -> { if (connected || client == null) finder.stop(); }); }
        @JavascriptInterface public void use(String host) { main.post(() -> { select(host); connect(); }); }
        @JavascriptInterface public void forget(String host) { main.post(() -> forgetTv(host)); }
        @JavascriptInterface public void pair(String host, String name, String service, String mac, String kind) {
            main.post(() -> startPairing(host, name, service, mac, kind));
        }
        @JavascriptInterface public void code(String code) { main.post(() -> submitCode(code)); }
        @JavascriptInterface public void cancelPair() { main.post(() -> { closePairing(); if (client == null) connect(); }); }
        @JavascriptInterface public void wake() { main.post(MainActivity.this::wakeTv); }
        @JavascriptInterface public void voice(boolean on) {
            main.post(() -> { if (on) startVoice(); else stopVoice(); });
        }
    }

    /** On Wi-Fi, or sharing its own hotspot, which a TV can join too. */
    private boolean onHomeNetwork() {
        return Net.lan(this) != null || !Net.localAddresses().isEmpty();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // ---- This phone's key ----------------------------------------------------------------

    private void withIdentity(Runnable then) {
        if (me != null) { then.run(); return; }
        work.execute(() -> {
            try {
                String k = prefs.getString("key", null), c = prefs.getString("cert", null);
                Identity id;
                if (k != null && c != null) {
                    id = Identity.load(Base64.decode(k, 0), Base64.decode(c, 0));
                } else {
                    id = Identity.create("appbucket-tv-remote");
                    prefs.edit().putString("key", Base64.encodeToString(id.key.getEncoded(), Base64.NO_WRAP))
                            .putString("cert", Base64.encodeToString(id.cert.getEncoded(), Base64.NO_WRAP)).commit();
                }
                main.post(() -> {
                    if (me == null) me = id;
                    if (!isDestroyed()) then.run();
                });
            } catch (Exception e) {
                tell("error", "text", "This phone could not create a pairing key: " + e.getMessage());
            }
        });
    }

    // ---- Saved TVs -----------------------------------------------------------------------

    private JSONObject saved(String host) {
        for (int i = 0; i < tvs.length(); i++) {
            JSONObject t = tvs.optJSONObject(i);
            if (t != null && t.optString("host").equals(host)) return t;
        }
        return null;
    }

    private void saveTvs() {
        prefs.edit().putString("tvs", tvs.toString()).putString("current", currentHost).apply();
        tellTvs();
    }

    private void select(String host) {
        currentHost = host;
        saveTvs();
    }

    private void forgetTv(String host) {
        JSONArray keep = new JSONArray();
        for (int i = 0; i < tvs.length(); i++) {
            JSONObject t = tvs.optJSONObject(i);
            if (t != null && !t.optString("host").equals(host)) keep.put(t);
        }
        tvs = keep;
        if (currentHost.equals(host)) {
            drop();
            currentHost = tvs.length() > 0 ? tvs.optJSONObject(0).optString("host") : "";
            saveTvs();
            connect();
        } else {
            saveTvs();
        }
    }

    private void foundTv(String host, String name, String service, String mac, String kind) {
        // A saved TV that got a new address from the router: follow it.
        for (int i = 0; i < tvs.length(); i++) {
            JSONObject t = tvs.optJSONObject(i);
            if (t == null || t.optString("host").equals(host)) continue;
            boolean same = !service.isEmpty() && service.equals(t.optString("service"))
                    || !mac.isEmpty() && mac.equalsIgnoreCase(t.optString("mac"));
            if (!same || saved(host) != null) continue;
            boolean current = t.optString("host").equals(currentHost);
            if (current && connected) continue; // Two TVs with the same name; this one is fine.
            try { t.put("host", host); } catch (JSONException ignored) { }
            if (current) currentHost = host;
            saveTvs();
            if (current) connect();
        }
        JSONObject t = saved(host);
        if (t != null && t.optString("service").isEmpty() && !service.isEmpty()) {
            try { t.put("service", service); } catch (JSONException ignored) { }
            saveTvs();
        }
        tell("found", "host", host, "name", name, "service", service, "mac", mac, "kind", kind);
    }

    // ---- Connection ----------------------------------------------------------------------

    private void drop() {
        clientNo++;
        connected = false;
        stopVoice();
        if (client != null) client.stop();
        client = null;
    }

    private void connect() {
        drop();
        JSONObject tv = saved(currentHost);
        if (tv == null) { tell("state", "s", "NONE"); return; }
        int no = clientNo;
        withIdentity(() -> {
            if (no != clientNo) return;
            client = tv.optString("kind").equals("lg")
                    ? new LgClient(dialer, me, currentHost, tv.optString("key"), tv.optString("cert"), listener(no, tv))
                    : new RemoteClient(dialer, me, currentHost, tv.optString("cert"), listener(no, tv));
            client.start();
        });
    }

    private RemoteClient.Listener listener(int no, JSONObject tv) {
        return new RemoteClient.Listener() {
            private int retries;

            private void on(Runnable r) { main.post(() -> { if (no == clientNo) r.run(); }); }

            @Override public void onState(RemoteClient.State s) {
                on(() -> {
                    connected = s == RemoteClient.State.CONNECTED;
                    if (connected) {
                        retries = 0;
                        finder.stop();
                    } else if (s == RemoteClient.State.RETRYING && ++retries == 3) {
                        finder.start(me); // Maybe the router gave the TV a new address.
                    }
                    tell("state", "s", s.name());
                });
            }
            @Override public void onCertificate(String fp) {
                on(() -> {
                    try { tv.put("cert", fp); } catch (JSONException ignored) { }
                    saveTvs();
                });
            }
            @Override public void onDevice(String vendor, String model, boolean hasVoice) {
                on(() -> {
                    if (tv.optString("name").isEmpty()) {
                        try { tv.put("name", (vendor + " " + model).trim()); } catch (JSONException ignored) { }
                        saveTvs();
                    }
                    tell("device", "voice", hasVoice);
                });
            }
            @Override public void onPower(boolean onNow) { on(() -> tell("power", "on", onNow)); }
            @Override public void onApp(String p) { on(() -> tell("app", "id", p)); }
            @Override public void onVolume(int l, int m, boolean mute) {
                on(() -> tell("volume", "level", l, "max", m, "muted", mute));
            }
            @Override public void onTextField(String label, String value) {
                on(() -> tell("field", "label", label, "value", value));
            }
            @Override public void onApps(Map<String, String> apps) {
                JSONArray list = new JSONArray();
                for (Map.Entry<String, String> a : apps.entrySet()) {
                    list.put(new JSONArray().put(a.getKey()).put(a.getValue()));
                }
                on(() -> tell("tvApps", "apps", list));
            }
            @Override public void onMac(String mac) {
                on(() -> {
                    if (mac.isEmpty() || mac.equals(tv.optString("mac"))) return;
                    try { tv.put("mac", mac); } catch (JSONException ignored) { }
                    saveTvs();
                });
            }
            @Override public void onVoiceReady(int session) {
                on(() -> {
                    if (!(MainActivity.this.client instanceof RemoteClient)) return;
                    RemoteClient client = (RemoteClient) MainActivity.this.client;
                    if (!speaking) {
                        client.endVoice(session);
                        return;
                    }
                    tell("voice", "s", "listening");
                    voice = new Voice(client, session, () -> tell("voice", "s", "done"));
                });
            }
        };
    }

    private void wakeTv() {
        JSONObject tv = saved(currentHost);
        String mac = tv == null ? "" : tv.optString("mac");
        tell("waking", "known", !mac.isEmpty());
        work.execute(() -> { for (String m : mac.split(",")) Net.wake(m); });
        if (client != null) client.retryNow();
        else connect();
    }

    // ---- Pairing -------------------------------------------------------------------------

    private JSONObject pairingTv;

    /** @param kind "", "lg", "lgpin" for pairing by PIN, or "auto" to find out */
    private void startPairing(String host, String name, String service, String mac, String kind) {
        closePairing();
        drop();
        finder.stop();
        int no = pairingNo;
        try {
            pairingTv = new JSONObject().put("host", host).put("name", name).put("service", service).put("mac", mac)
                    .put("cert", "").put("kind", kind.startsWith("lg") ? "lg" : "");
        } catch (JSONException ignored) { }
        if (kind.startsWith("lg")) {
            withIdentity(() -> new Thread(() -> pairLg(no, host, kind.equals("lgpin")), "lg-pairing").start());
            return;
        }
        if (kind.equals("auto")) {
            withIdentity(() -> work.execute(() -> {
                String k = "";
                try { Pairing.identify(dialer, me, host); } catch (Exception notAndroid) {
                    try { LgPairing.identify(dialer, me, host); k = "lg"; } catch (Exception neither) { }
                }
                String found = k;
                main.post(() -> { if (no == pairingNo) startPairing(host, name, service, mac, found); });
            }));
            return;
        }
        withIdentity(() -> work.execute(() -> {
            try {
                String[] who = Pairing.identify(dialer, me, host);
                Pairing p = new Pairing(dialer, me, host, Build.MODEL);
                main.post(() -> {
                    if (no != pairingNo) { closeLater(p); return; }
                    pairing = p;
                    try {
                        if (!who[1].isEmpty()) pairingTv.put("mac", who[1]);
                        if (pairingTv.optString("name").isEmpty()) pairingTv.put("name", who[0]);
                    } catch (JSONException ignored) { }
                    tell("pair", "s", "code");
                });
            } catch (Exception e) {
                main.post(() -> { if (no == pairingNo) tell("pair", "s", "unreachable"); });
            }
        }));
    }

    /** Runs on its own thread, because it waits for the owner to answer on the TV. */
    private void pairLg(int no, String host, boolean pin) {
        String result;
        try (LgPairing p = new LgPairing(dialer, me, host, pin)) {
            main.post(() -> {
                if (no != pairingNo) { new Thread(p::close).start(); return; }
                lgPairing = p;
                tell("pair", "s", pin ? "pin" : "prompt");
            });
            while (!p.await()) main.post(() -> { if (no == pairingNo) tell("pair", "s", "wrongpin"); });
            main.post(() -> {
                if (no != pairingNo) return;
                lgPairing = null;
                try {
                    pairingTv.put("name", p.name).put("service", p.id).put("key", p.key).put("cert", p.certificate);
                } catch (JSONException ignored) { }
                savePaired();
            });
            return;
        } catch (LgPairing.Refused e) {
            result = "refused";
        } catch (Exception e) {
            result = "unreachable";
        }
        String r = result;
        main.post(() -> { if (no == pairingNo) { lgPairing = null; tell("pair", "s", r); } });
    }

    private void savePaired() {
        pairingNo++;
        String host = pairingTv.optString("host");
        JSONArray next = new JSONArray();
        for (int i = 0; i < tvs.length(); i++) {
            if (!tvs.optJSONObject(i).optString("host").equals(host)) next.put(tvs.optJSONObject(i));
        }
        tvs = next.put(pairingTv);
        select(host);
        connect();
        tell("pair", "s", "ok");
    }

    private void submitCode(String code) {
        LgPairing lg = lgPairing;
        if (lg != null) {
            work.execute(() -> {
                try { lg.submit(code); } catch (IOException e) { lg.close(); } // The waiting thread reports it.
            });
            return;
        }
        Pairing p = pairing;
        int no = pairingNo;
        if (p == null) { tell("pair", "s", "expired"); return; }
        work.execute(() -> {
            String result;
            try {
                p.submit(code);
                result = "ok";
            } catch (Pairing.WrongCode e) {
                result = "wrong";
            } catch (Exception e) {
                result = "expired";
            }
            String r = result;
            main.post(() -> {
                if (no != pairingNo) return;
                if (!"wrong".equals(r)) closePairing();
                if ("ok".equals(r)) savePaired();
                else tell("pair", "s", r);
            });
        });
    }

    private void closePairing() {
        pairingNo++;
        if (pairing != null) closeLater(pairing);
        pairing = null;
        LgPairing lg = lgPairing;
        if (lg != null) new Thread(lg::close).start();
        lgPairing = null;
    }

    private void closeLater(Pairing p) {
        new Thread(p::close).start(); // Not on the main thread: closing talks to the network.
    }

    // ---- Voice ---------------------------------------------------------------------------

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, ASK_MIC);
            tell("voice", "s", "asking");
            return;
        }
        speaking = client instanceof RemoteClient && ((RemoteClient) client).startVoice();
        if (!speaking) tell("voice", "s", "unsupported");
    }

    private void stopVoice() {
        speaking = false;
        if (voice != null) voice.stop();
        voice = null;
    }
}
