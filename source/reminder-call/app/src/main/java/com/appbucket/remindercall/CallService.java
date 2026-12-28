package com.appbucket.remindercall;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import com.appbucket.remindercall.core.Plan;
import com.appbucket.remindercall.core.Rem;
import com.appbucket.remindercall.core.Say;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Locale;

/** The call: rings, speaks when answered, and redials when missed. */
public class CallService extends Service {
    static final String ANSWER = "answer", END = "end", SNOOZE = "snooze", REPEAT = "repeat";
    private static final long RING_MS = 45_000, IDLE_MS = 60_000;

    static class Call {
        String id, title, link = "";
        long event, since;
        boolean talking;
        /** Shown on the call screen when the phone can't speak. */
        String note = "";
    }

    /** The call on screen now, and who wants to hear about changes to it. Main thread only. */
    static Call now;
    static Runnable watcher;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Call> waiting = new ArrayDeque<>();
    private final Runnable miss = this::missed;
    private final Runnable idle = () -> finish("Answered");
    private MediaPlayer ringer;
    private Vibrator vibrator;
    private TextToSpeech tts;
    private boolean voiceReady, voiceFailed, wantSpeech;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock wake;
    private int spoken;

    static void ring(Context c, String id, long event) {
        try {
            c.startForegroundService(new Intent(c, CallService.class).putExtra("id", id).putExtra("event", event));
        } catch (IllegalStateException e) { // Android 12 with exact alarms turned off doesn't let the app ring.
            Log.w(Alarms.TAG, "ring " + e);
            Rem r = Store.get(c, id);
            if (r != null) Notes.missed(c, r, event, "Allow exact alarms in the app's settings so it can ring.");
        }
    }

    static void tell(Context c, String action) { c.startService(new Intent(c, CallService.class).setAction(action)); }

    private static AudioAttributes sound(int content) {
        // The alarm volume, so a phone on silent still rings.
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(content).build();
    }

    @Override public void onCreate() {
        super.onCreate();
        Notes.channels(this);
        vibrator = getSystemService(Vibrator.class);
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReminderCall:call");
        wake.acquire(10 * 60_000);
        tts = new TextToSpeech(getApplicationContext(), status -> main.post(() -> voice(status)));
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        String id = i == null ? null : i.getStringExtra("id");
        if (id != null) {
            Call k = new Call();
            k.id = id;
            k.event = i.getLongExtra("event", 0);
            Rem r = Store.get(this, id);
            k.title = id.equals(Alarms.TEST) ? "Test call" : r == null ? "Reminder" : r.title;
            if (r != null) k.link = r.link;
            if (now == null) begin(k);
            else {
                show(); // Each start must show its notification again.
                waiting.add(k);
            }
            return START_NOT_STICKY;
        }
        if (now == null) { // A button from a call that has already ended.
            stopSelf();
            return START_NOT_STICKY;
        }
        String a = i == null ? "" : String.valueOf(i.getAction());
        if (a.equals(ANSWER) && !now.talking) answer();
        else if (a.equals(REPEAT) && now.talking) { spoken = 1; speak(); }
        else if (a.equals(SNOOZE)) snooze();
        else if (a.equals(END)) { if (now.talking) finish("Answered"); else decline(); }
        return START_NOT_STICKY;
    }

    private void show() {
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(Notes.CALL, Notes.call(this, now), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(Notes.CALL, Notes.call(this, now));
    }

    private void changed() { if (watcher != null) watcher.run(); }

    private void begin(Call k) {
        now = k;
        k.since = System.currentTimeMillis();
        Notes.clear(this, k.id);
        show();
        Log.i(Alarms.TAG, "ringing " + k.title);
        if (MainActivity.visible) startActivity(new Intent(this, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AudioManager am = getSystemService(AudioManager.class);
        boolean onPhone = am.getMode() == AudioManager.MODE_IN_CALL || am.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        boolean quiet = !Store.loud(this) && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        if (!onPhone && !quiet) {
            takeFocus(am);
            Uri tone = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE);
            if (!play(tone)) play(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
        }
        if (quiet && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) Log.i(Alarms.TAG, "silent");
        else vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 900, 700}, 0), sound(AudioAttributes.CONTENT_TYPE_SONIFICATION));
        main.postDelayed(miss, RING_MS);
        changed();
    }

    private void takeFocus(AudioManager am) {
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(sound(AudioAttributes.CONTENT_TYPE_SONIFICATION)).build();
        am.requestAudioFocus(focus);
    }

    private boolean play(Uri tone) {
        if (tone == null) return false;
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(sound(AudioAttributes.CONTENT_TYPE_SONIFICATION));
            p.setDataSource(this, tone);
            p.setLooping(true);
            p.prepare();
            p.start();
            ringer = p;
            return true;
        } catch (Exception e) { // A ringtone file that was deleted or can't be read.
            p.release();
            Log.w(Alarms.TAG, "ringtone " + e);
            return false;
        }
    }

    private void quiet() {
        main.removeCallbacks(miss);
        main.removeCallbacks(idle);
        if (ringer != null) { ringer.release(); ringer = null; }
        vibrator.cancel();
    }

    private void answer() {
        quiet();
        now.talking = true;
        now.since = System.currentTimeMillis();
        if (focus == null) takeFocus(getSystemService(AudioManager.class));
        show();
        spoken = 0;
        speak();
        Log.i(Alarms.TAG, "answered " + now.title);
        changed();
    }

    private void voice(int status) {
        if (tts == null) return;
        if (status == TextToSpeech.SUCCESS) {
            int r = tts.setLanguage(new Locale("en", "IN"));
            if (r < TextToSpeech.LANG_AVAILABLE) r = tts.setLanguage(Locale.ENGLISH);
            voiceReady = r >= TextToSpeech.LANG_AVAILABLE;
        }
        voiceFailed = !voiceReady;
        if (voiceReady) {
            tts.setAudioAttributes(sound(AudioAttributes.CONTENT_TYPE_SPEECH));
            tts.setSpeechRate(0.95f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { main.post(CallService.this::said); }
                @SuppressWarnings("deprecation") @Override public void onError(String id) { main.post(() -> cannotSpeak()); }
            });
        }
        if (wantSpeech) speak();
    }

    private void speak() {
        if (now == null) return;
        main.removeCallbacks(idle);
        main.postDelayed(idle, IDLE_MS);
        wantSpeech = !voiceReady && !voiceFailed;
        if (voiceFailed) { cannotSpeak(); return; }
        if (!voiceReady) return;
        String text = now.id.equals(Alarms.TEST)
                ? (Store.name(this).isEmpty() ? "Hello." : "Hi " + Store.name(this) + ".") + " This is a test call. Your reminder calls are working."
                : Say.call(Store.name(this), now.title, Plan.time(now.event), LocalDateTime.now());
        Log.i(Alarms.TAG, "say " + text);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "call") != TextToSpeech.SUCCESS) cannotSpeak();
    }

    /** Says it twice, because people often miss the first few words. */
    private void said() {
        if (now == null || !now.talking) return;
        if (++spoken < 2) main.postDelayed(() -> { if (now != null && now.talking && spoken == 1) speak(); }, 900);
    }

    private void cannotSpeak() {
        if (now == null) return;
        now.note = "This phone has no English voice installed, so the reminder can't be read out.";
        Log.w(Alarms.TAG, "no voice");
        changed();
    }

    private void missed() {
        Call k = now;
        Log.i(Alarms.TAG, "missed " + k.title);
        Rem r = Store.get(this, k.id);
        if (r != null) {
            r.last = "Missed";
            if (r.tries < Plan.REDIALS) {
                r.tries++;
                r.retryAt = System.currentTimeMillis() + Plan.REDIAL_MINUTES * 60_000L;
                r.retryEvent = k.event;
                Notes.missed(this, r, k.event, "Calling again in " + Plan.REDIAL_MINUTES + " minutes.");
            } else {
                Notes.missed(this, r, k.event, "Called " + (Plan.REDIALS + 1) + " times.");
            }
            Alarms.schedule(this, r);
        }
        over();
    }

    private void snooze() {
        Rem r = Store.get(this, now.id);
        if (r != null) {
            r.tries = 0;
            r.retryAt = System.currentTimeMillis() + Plan.SNOOZE_MINUTES * 60_000L;
            r.retryEvent = now.event;
            r.last = "Snoozed";
            Alarms.schedule(this, r);
        }
        over();
    }

    private void decline() {
        if (!now.id.equals(Alarms.TEST)) Notes.declined(this, now.id, now.title, now.event);
        finish("Declined");
    }

    private void finish(String how) {
        Rem r = now == null ? null : Store.get(this, now.id);
        if (r != null) {
            r.last = how;
            Store.put(this, r);
        }
        Log.i(Alarms.TAG, "ended " + how);
        over();
    }

    private void over() {
        quiet();
        wantSpeech = false;
        if (voiceReady) tts.stop();
        if (focus != null) {
            getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
            focus = null;
        }
        now = null;
        changed();
        Call k = waiting.poll();
        if (k != null) begin(k);
        else {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    @Override public void onDestroy() {
        quiet();
        now = null;
        changed();
        if (tts != null) { tts.shutdown(); tts = null; }
        if (wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
