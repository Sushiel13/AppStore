package com.appbucket.remindercall;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.appbucket.remindercall.core.Plan;
import com.appbucket.remindercall.core.Say;

import java.time.LocalDateTime;
import java.util.Locale;

/** The full-screen call, shown over the lock screen. */
public class CallActivity extends Activity {
    private static final int INK = 0xFF1B2350, SIGN = 0xFFFFC61A, GREEN = 0xFF0F7A41, RED = 0xFFC8281F, WHITE = 0xFFFFFFFF;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private final Runnable watch = this::draw;
    private Typeface bold, medium;
    private LinearLayout root;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_ALARM);
        bold = Typeface.createFromAsset(getAssets(), "fonts/baloo700.ttf");
        medium = Typeface.createFromAsset(getAssets(), "fonts/baloo500.ttf");
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(SIGN);
        int p = dp(24);
        root.setPadding(p, p, p, p);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, in) -> {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(p + i.left, p + i.top, p + i.right, p + i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        CallService.watcher = watch;
        handle(getIntent());
        draw();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
        draw();
    }

    private void handle(Intent i) {
        if (CallService.ANSWER.equals(i.getAction()) && CallService.now != null) CallService.tell(this, CallService.ANSWER);
    }

    @Override protected void onDestroy() {
        if (CallService.watcher == watch) CallService.watcher = null;
        main.removeCallbacks(tick);
        super.onDestroy();
    }

    /** Back doesn't end the call. The notification brings this screen back. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { moveTaskToBack(true); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void draw() {
        main.removeCallbacks(tick);
        CallService.Call k = CallService.now;
        if (k == null) {
            finishAndRemoveTask();
            return;
        }
        root.removeAllViews();
        LocalDateTime event = Plan.time(k.event);
        boolean test = k.id.equals(Alarms.TEST);

        status = text(k.talking ? "0:00" : "Reminder call", 20, medium);
        add(status, 0, 12);
        space(1);
        TextView title = text(k.title, k.title.length() > 40 ? 32 : k.title.length() > 18 ? 40 : 52, bold);
        title.setMaxLines(5);
        title.setLineSpacing(0, 0.9f);
        add(title, 0, 0);
        if (!test) add(text("At " + Say.clock(event), 28, medium), 0, 8);
        if (k.talking && !test) add(text(Say.gap(event, LocalDateTime.now()), 18, medium), 0, 2);
        if (!k.note.isEmpty()) add(text(k.note, 16, medium), 0, 16);
        space(2);

        if (!k.talking) {
            LinearLayout row = row();
            row.addView(round("Decline", RED, 135, CallService.END), cell());
            row.addView(round("Answer", GREEN, 0, CallService.ANSWER), cell());
            add(row, -1, 24);
        } else {
            if (!k.link.isEmpty()) {
                TextView join = pill("Join meeting", GREEN, WHITE);
                join.setOnClickListener(v -> join(k.link));
                add(join, -1, 0);
            }
            LinearLayout row = row();
            TextView again = pill("Say it again", INK, WHITE);
            again.setOnClickListener(v -> CallService.tell(this, CallService.REPEAT));
            row.addView(again, half(0, 6));
            if (!test) {
                TextView later = pill("Snooze " + Plan.SNOOZE_MINUTES + " min", INK, WHITE);
                later.setOnClickListener(v -> CallService.tell(this, CallService.SNOOZE));
                row.addView(later, half(6, 0));
            }
            add(row, -1, 12);
            LinearLayout end = row();
            end.addView(round("End call", RED, 135, CallService.END), cell());
            add(end, -1, 28);
            tick();
        }
        root.requestApplyInsets();
    }

    private void tick() {
        CallService.Call k = CallService.now;
        if (k == null || !k.talking) return;
        long s = (System.currentTimeMillis() - k.since) / 1000;
        status.setText(String.format(Locale.ENGLISH, "%d:%02d", s / 60, s % 60));
        main.postDelayed(tick, 1000);
    }

    private void join(String link) {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (!km.isKeyguardLocked()) { open(link); return; }
        km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { open(link); }
        });
    }

    private void open(String link) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CallService.tell(this, CallService.END);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app on this phone can open the meeting link.", Toast.LENGTH_LONG).show();
        }
    }

    private TextView text(String s, float sp, Typeface f) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTypeface(f);
        t.setTextColor(INK);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }

    private void add(View v, int width, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                width == 0 ? LinearLayout.LayoutParams.WRAP_CONTENT : LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(top);
        root.addView(v, p);
    }

    private void space(float weight) { root.addView(new View(this), new LinearLayout.LayoutParams(1, 0, weight)); }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER);
        return r;
    }

    private LinearLayout.LayoutParams cell() { return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1); }

    private LinearLayout.LayoutParams half(int left, int right) {
        LinearLayout.LayoutParams p = cell();
        p.leftMargin = dp(left);
        p.rightMargin = dp(right);
        return p;
    }

    private TextView pill(String s, int back, int fore) {
        TextView t = text(s, 18, bold);
        t.setTextColor(fore);
        t.setMinHeight(dp(56));
        GradientDrawable g = new GradientDrawable();
        g.setColor(back);
        g.setCornerRadius(dp(14));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), g, null));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private View round(String label, int back, int turn, String action) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView b = new ImageView(this);
        b.setImageResource(R.drawable.ic_call);
        b.setRotation(turn);
        int p = dp(22);
        b.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(back);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), g, null));
        b.setContentDescription(label);
        b.setOnClickListener(v -> CallService.tell(this, action));
        box.addView(b, new LinearLayout.LayoutParams(dp(80), dp(80)));
        TextView t = text(label, 18, medium);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.addView(t, lp);
        return box;
    }
}
