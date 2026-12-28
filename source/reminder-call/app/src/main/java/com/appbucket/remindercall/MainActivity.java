package com.appbucket.remindercall;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.appbucket.remindercall.core.Parse;
import com.appbucket.remindercall.core.Plan;
import com.appbucket.remindercall.core.Rem;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

/** Shows the list and the forms (assets/index.html) and connects them to the phone. */
public class MainActivity extends Activity {
    private static final int VOICE = 7, NOTIFY = 8;
    static boolean visible;
    private WebView web;
    private boolean ready;
    private String shared;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Notes.channels(this);
        Alarms.restoreAll(this);
        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFFFFC61A);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public void onPageFinished(WebView v, String url) {
                ready = true;
                web.requestApplyInsets();
                share();
            }
        });
        web.addJavascriptInterface(new Bridge(), "Phone");
        root.addView(web);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController wc = getWindow().getInsetsController();
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (wc != null) wc.setSystemBarsAppearance(light, light);
            web.setOnApplyWindowInsetsListener((v, in) -> {
                Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keys = in.getInsets(WindowInsets.Type.ime()).bottom;
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) web.getLayoutParams();
                if (p.bottomMargin != keys) {
                    p.bottomMargin = keys;
                    web.setLayoutParams(p);
                }
                float d = getResources().getDisplayMetrics().density;
                js(String.format(Locale.ENGLISH, "insets(%f,%f)", bars.top / d, keys > 0 ? 0 : bars.bottom / d));
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        take(getIntent());
        web.loadUrl("file:///android_asset/index.html");
    }

    private void js(String code) { if (ready) web.evaluateJavascript(code, null); }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        take(i);
        share();
    }

    private void take(Intent i) {
        if (Intent.ACTION_SEND.equals(i.getAction())) shared = i.getStringExtra(Intent.EXTRA_TEXT);
    }

    private void share() {
        if (!ready || shared == null) return;
        js("compose(" + JSONObject.quote(shared) + ")");
        shared = null;
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        web.onResume();
        js("refresh()");
    }

    @Override protected void onPause() {
        visible = false;
        super.onPause();
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("goBack()", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != VOICE || result != RESULT_OK || data == null) return;
        ArrayList<String> heard = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (heard != null && !heard.isEmpty()) js("compose(" + JSONObject.quote(heard.get(0)) + ")");
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == NOTIFY && results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED
                && Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
            notificationSettings(); // Android won't ask again, so open the switch itself.
        js("refresh()");
    }

    private void notificationSettings() {
        go(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private Uri me() { return Uri.fromParts("package", getPackageName(), null); }

    private void go(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me()));
        }
    }

    /** What could stop a call from ringing on this phone. */
    private JSONObject checks() throws JSONException {
        NotificationManager nm = getSystemService(NotificationManager.class);
        AudioManager am = getSystemService(AudioManager.class);
        boolean channel = nm.getNotificationChannel("calls").getImportance() >= NotificationManager.IMPORTANCE_HIGH;
        return new JSONObject()
                .put("notify", nm.areNotificationsEnabled() && channel)
                .put("full", Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent())
                .put("exact", Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager.class).canScheduleExactAlarms())
                .put("battery", getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
                .put("volume", am.getStreamVolume(AudioManager.STREAM_ALARM) > am.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 4)
                .put("maker", Build.MANUFACTURER.toLowerCase(Locale.ENGLISH));
    }

    private static Rem form(JSONObject o) {
        Rem r = Store.read(o);
        r.done = r.retryAt = r.retryEvent = r.planAt = r.planEvent = 0;
        r.tries = 0;
        r.last = "";
        return r;
    }

    private class Bridge {
        @JavascriptInterface public String state() throws JSONException {
            JSONArray list = new JSONArray();
            for (Rem r : Store.all(MainActivity.this)) list.put(Store.write(r));
            return new JSONObject().put("list", list).put("name", Store.name(MainActivity.this))
                    .put("loud", Store.loud(MainActivity.this))
                    .put("setUp", Store.prefs(MainActivity.this).getBoolean("setUp", false))
                    .put("checks", checks()).toString();
        }

        @JavascriptInterface public String parse(String text) throws JSONException {
            Parse p = Parse.of(text, LocalDateTime.now());
            return new JSONObject().put("title", p.title).put("link", p.link).put("date", p.at.toLocalDate().toString())
                    .put("hour", p.at.getHour()).put("minute", p.at.getMinute()).put("days", p.days).put("lead", p.lead)
                    .put("timed", p.timed).toString();
        }

        /** When a filled-in form would call, in ms. 0 means its time has passed. */
        @JavascriptInterface public String when(String json) throws JSONException {
            Rem r = form(new JSONObject(json));
            LocalDateTime now = LocalDateTime.now(), e = Plan.next(r, now);
            return String.valueOf(e == null ? 0 : Alarms.ms(Plan.callAt(e, r.lead, now)));
        }

        @JavascriptInterface public void save(String json) throws JSONException {
            Rem r = form(new JSONObject(json));
            if (r.id.isEmpty()) r.id = UUID.randomUUID().toString();
            Notes.clear(MainActivity.this, r.id);
            Alarms.schedule(MainActivity.this, r);
        }

        @JavascriptInterface public void remove(String id) {
            Alarms.cancel(MainActivity.this, id);
            Notes.clear(MainActivity.this, id);
            Store.remove(MainActivity.this, id);
        }

        @JavascriptInterface public void set(String name, boolean loud) {
            Store.prefs(MainActivity.this).edit().putString("name", name.trim()).putBoolean("loud", loud).putBoolean("setUp", true).apply();
        }

        /** Rings in 5 seconds, so there's time to lock the phone. */
        @JavascriptInterface public void test() { Alarms.set(MainActivity.this, Alarms.TEST, System.currentTimeMillis() + 5000); }

        @JavascriptInterface public void listen() {
            runOnUiThread(() -> {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "What should I call you about, and when?");
                try {
                    startActivityForResult(i, VOICE);
                } catch (ActivityNotFoundException e) {
                    js("toast('This phone has no voice typing. Type the reminder instead.')");
                }
            });
        }

        @SuppressLint("BatteryLife") // A reminder that doesn't ring is useless, so asking is justified.
        @JavascriptInterface public void fix(String what) {
            runOnUiThread(() -> {
                switch (what) {
                    case "notify":
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
                        else notificationSettings();
                        break;
                    case "full":
                        if (Build.VERSION.SDK_INT >= 34) go(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, me()));
                        break;
                    case "exact":
                        if (Build.VERSION.SDK_INT >= 31) go(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, me()));
                        break;
                    case "battery":
                        go(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me()));
                        break;
                    case "volume":
                        go(new Intent(Settings.ACTION_SOUND_SETTINGS));
                        break;
                    default:
                        go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me()));
                }
            });
        }
    }
}
