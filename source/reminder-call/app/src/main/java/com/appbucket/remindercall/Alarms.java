package com.appbucket.remindercall;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import com.appbucket.remindercall.core.Plan;
import com.appbucket.remindercall.core.Rem;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** Sets the phone's alarm for each reminder's next call. */
final class Alarms {
    static final String TAG = "ReminderCall";
    static final String TEST = "test";
    /** An alarm this late means the phone was off or the app was stopped. */
    private static final long LATE = 90_000;

    private Alarms() {}

    static long ms(LocalDateTime t) { return t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); }

    /** Works out the next call for a reminder, saves it and sets the alarm. */
    static void schedule(Context c, Rem r) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime e = Plan.next(r, now);
        r.planAt = 0;
        r.planEvent = 0;
        if (e != null) {
            r.planAt = ms(Plan.callAt(e, r.lead, now));
            r.planEvent = Plan.sec(e);
        }
        if (r.retryAt > 0 && (r.planAt == 0 || r.retryAt <= r.planAt)) {
            r.planAt = r.retryAt;
            r.planEvent = r.retryEvent;
        }
        Store.put(c, r);
        if (r.planAt == 0) cancel(c, r.id);
        else set(c, r.id, r.planAt);
        Log.i(TAG, "plan " + r.title + " " + (r.planAt == 0 ? "none" : (r.planAt - System.currentTimeMillis()) / 1000 + "s"));
    }

    static void set(Context c, String id, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            // Only possible on Android 12, where the person can turn exact alarms off. Settings shows how to fix it.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c, id));
            return;
        }
        // Alarm-clock alarms ring on time even in battery saving and deep sleep.
        PendingIntent show = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), intent(c, id));
    }

    static void cancel(Context c, String id) { c.getSystemService(AlarmManager.class).cancel(intent(c, id)); }

    private static PendingIntent intent(Context c, String id) {
        Intent i = new Intent(c, AlarmReceiver.class).setData(Uri.fromParts("reminder", id, null));
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** An alarm went off: note what it was for, plan the next one, and make the call. */
    static void fire(Context c, String id) {
        if (id.equals(TEST)) {
            CallService.ring(c, TEST, Plan.sec(LocalDateTime.now()));
            return;
        }
        Rem r = Store.get(c, id);
        if (r == null || r.planAt == 0) return;
        long event = r.planEvent;
        if (r.retryAt > 0 && r.planAt == r.retryAt) {
            r.retryAt = 0;
        } else {
            r.done = event;
            r.retryAt = 0;
            r.tries = 0;
        }
        schedule(c, r);
        CallService.ring(c, id, event);
    }

    /** After a restart, an update or a clock change, and whenever the app opens. */
    static void restoreAll(Context c) {
        long now = System.currentTimeMillis();
        for (Rem r : Store.all(c)) {
            if (r.planAt > 0 && r.planAt <= now) {
                if (r.planAt > now - LATE) { // Due this moment: let it ring.
                    set(c, r.id, r.planAt);
                    continue;
                }
                if (r.retryAt == 0 || r.planAt != r.retryAt) r.done = r.planEvent;
                r.retryAt = 0;
                r.last = "Missed";
                Notes.missed(c, r, r.planEvent, "Your phone was off or the app was stopped at call time.");
            }
            schedule(c, r);
        }
    }
}
