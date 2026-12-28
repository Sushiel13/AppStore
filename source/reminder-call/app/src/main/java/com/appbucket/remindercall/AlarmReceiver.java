package com.appbucket.remindercall;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i.getData() != null) Alarms.fire(c, i.getData().getSchemeSpecificPart());
    }
}
