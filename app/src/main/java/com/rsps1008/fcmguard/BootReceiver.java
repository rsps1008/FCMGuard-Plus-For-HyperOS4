package com.rsps1008.fcmguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        NightFcmProtection night = NightFcmProtection.get(context);
        night.whenReady(() -> {
            try {
                if (intent != null && Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                    TimelineRecovery.ensureScheduled(context);
                }
                if (GuardService.hasEnabledProtection(context)) GuardService.startFromBoot(context);
            } catch (Throwable error) {
                night.serviceFailure(error);
            } finally {
                pending.finish();
            }
        });
    }
}
