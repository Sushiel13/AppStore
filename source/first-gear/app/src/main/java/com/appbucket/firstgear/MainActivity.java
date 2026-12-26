package com.appbucket.firstgear;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Insets;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.util.Locale;

/** Shows the game (assets/index.html) full screen and lends it the phone's voice. */
public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;
    private volatile boolean canSpeak;

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        tts = new TextToSpeech(getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS || tts == null) return;
            int r = tts.setLanguage(new Locale("en", "IN"));
            if (r < TextToSpeech.LANG_AVAILABLE) r = tts.setLanguage(Locale.ENGLISH);
            canSpeak = r >= TextToSpeech.LANG_AVAILABLE;
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF24272D);
        web = new WebView(this);
        web.setBackgroundColor(0xFF24272D);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true); // Holding a pedal must not select text.
        web.setHapticFeedbackEnabled(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true); // Keeps the stars.
        web.getSettings().setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "Gear");
        root.addView(web);
        web.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> {
            int[] p = new int[2];
            v.getLocationOnScreen(p);
            Log.i("FirstGear", "offset " + p[0] + "," + p[1]);
        }));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            root.setOnApplyWindowInsetsListener((v, in) -> {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");
    }

    @SuppressWarnings("deprecation")
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) return;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    @Override protected void onPause() {
        web.evaluateJavascript("window.appPause&&appPause(true)", null);
        if (canSpeak) tts.stop();
        web.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.appPause&&appPause(false)", null);
    }

    @Override protected void onDestroy() {
        canSpeak = false;
        if (tts != null) tts.shutdown();
        web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.goBack?goBack():false", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    private class Bridge {
        @JavascriptInterface public void speak(String text) {
            if (!canSpeak) return;
            if (text == null || text.isEmpty()) tts.stop();
            else tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "coach");
        }

        /** Read by the emulator test. */
        @JavascriptInterface public void log(String text) { Log.i("FirstGear", text); }
    }
}
