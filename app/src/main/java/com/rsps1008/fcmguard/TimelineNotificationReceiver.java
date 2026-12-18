package com.rsps1008.fcmguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class TimelineNotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (TimelineRestartMonitor.ACTION_IGNORE.equals(intent.getAction())) TimelineRestartMonitor.ignore(context);
        else if (TimelineDisplayDensity.ACTION_RESTORE.equals(intent.getAction())
                && !TimelineDisplayDensity.restore(context)) TimelineDisplayDensity.notifyRestoreRequired(context);
    }
}
