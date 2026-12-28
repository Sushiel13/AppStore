package com.appbucket.remindercall;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i.getAction() != null) Alarms.restoreAll(c);
    }
}
