package com.appbucket.remindercall;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.appbucket.remindercall.core.Plan;
import com.appbucket.remindercall.core.Rem;
import com.appbucket.remindercall.core.Say;

/** Notifications: the incoming call itself, and the note left after a call that wasn't answered. */
final class Notes {
    static final int CALL = 1;
    private static final int SIGN = 0xFFFFC61A;

    private Notes() {}

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel calls = new NotificationChannel("calls", "Incoming calls", NotificationManager.IMPORTANCE_HIGH);
        calls.setSound(null, null); // CallService plays the ringtone.
        calls.enableVibration(false);
        calls.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(calls);
        nm.createNotificationChannel(new NotificationChannel("missed", "Missed and declined calls", NotificationManager.IMPORTANCE_DEFAULT));
    }

    static Notification call(Context c, CallService.Call k) {
        PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, CallActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent answer = PendingIntent.getActivity(c, 2,
                new Intent(c, CallActivity.class).setAction(CallService.ANSWER), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent end = PendingIntent.getService(c, 3,
                new Intent(c, CallService.class).setAction(CallService.END), PendingIntent.FLAG_IMMUTABLE);
        String when = "At " + Say.clock(Plan.time(k.event));
        Notification.Builder b = new Notification.Builder(c, "calls")
                .setSmallIcon(R.drawable.ic_call).setColor(SIGN)
                .setContentTitle(k.title).setContentText(k.talking ? "On call" : when)
                .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open);
        if (!k.talking) b.setFullScreenIntent(open, true);
        if (Build.VERSION.SDK_INT >= 31) {
            Person who = new Person.Builder().setName(k.title).setImportant(true).build();
            b.setStyle(k.talking ? Notification.CallStyle.forOngoingCall(who, end)
                    : Notification.CallStyle.forIncomingCall(who, end, answer));
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        } else {
            Icon i = Icon.createWithResource(c, R.drawable.ic_call);
            b.addAction(new Notification.Action.Builder(i, k.talking ? "End call" : "Decline", end).build());
            if (!k.talking) b.addAction(new Notification.Action.Builder(i, "Answer", answer).build());
        }
        return b.build();
    }

    static void missed(Context c, Rem r, long event, String text) { note(c, r.id, "Missed reminder call: " + r.title, event, text); }

    static void declined(Context c, String id, String title, long event) { note(c, id, title, event, "You declined the reminder call."); }

    private static void note(Context c, String id, String title, long event, String text) {
        channels(c);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        String full = "For " + Say.clock(Plan.time(event)) + ". " + text;
        c.getSystemService(NotificationManager.class).notify(id, 2, new Notification.Builder(c, "missed")
                .setSmallIcon(R.drawable.ic_call).setColor(SIGN).setContentTitle(title).setContentText(full)
                .setStyle(new Notification.BigTextStyle().bigText(full)).setAutoCancel(true).setContentIntent(open).build());
    }

    static void clear(Context c, String id) { c.getSystemService(NotificationManager.class).cancel(id, 2); }
}
