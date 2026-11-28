package com.rsps1008.fcmguard;

import android.content.Context;
import android.content.Intent;

/**
 * Best-effort FCM/MCS reconnect kick without ADB, Shizuku or root.
 * Mirrors the heartbeat intents used by HeartbeatFixerForFCM.
 */
public final class FcmReconnect {
    static final String ACTION_GTALK_HEARTBEAT =
            "com.google.android.intent.action.GTALK_HEARTBEAT";
    static final String ACTION_MCS_HEARTBEAT =
            "com.google.android.intent.action.MCS_HEARTBEAT";
    static final String ACTION_GCM_RECONNECT =
            "com.google.android.intent.action.GCM_RECONNECT";
    static final String ACTION_MIPUSH_REFRESH_ALLOWLIST =
            "com.xiaomi.mipush.REFRESH_WHITE_LIST_ACTION";
    private static final String GMS_PACKAGE = "com.google.android.gms";

    private static final String[] TARGET_PACKAGES = {
            GMS_PACKAGE,
            "com.google.android.gsf"
    };

    public interface BroadcastSink {
        void send(String action, String targetPackage, boolean mipushThaw);
    }

    private FcmReconnect() {}

    /** Dispatch only. A normal UID cannot verify that GMS accepted or connected. */
    public static void requestGcmReconnect(Context context) {
        sendBroadcastSafe(context, ACTION_GCM_RECONNECT, GMS_PACKAGE, false);
    }

    /**
     * Dispatches Xiaomi's exported MiPush allowlist helper with option -1, which thaws
     * an already-frozen owner GMS UID without changing MiPush membership.
     */
    public static void thawOwnerGms(Context context) {
        sendBroadcastSafe(context, ACTION_MIPUSH_REFRESH_ALLOWLIST, "android", true);
    }

    public static boolean kick(Context context) {
        return kick((action, targetPackage, mipushThaw) ->
                sendBroadcastSafe(context, action, targetPackage, mipushThaw));
    }

    static boolean kick(BroadcastSink sink) {
        try {
            sink.send(ACTION_MIPUSH_REFRESH_ALLOWLIST, "android", true);
        } catch (Throwable ignored) {}
        boolean sent = false;
        for (String target : TARGET_PACKAGES) {
            try {
                sink.send(ACTION_GTALK_HEARTBEAT, target, false);
                sink.send(ACTION_MCS_HEARTBEAT, target, false);
                sent = true;
            } catch (Throwable ignored) {
            }
        }
        try {
            sink.send(ACTION_GCM_RECONNECT, GMS_PACKAGE, false);
        } catch (Throwable ignored) {}
        return sent;
    }

    private static void sendBroadcastSafe(
            Context context, String action, String targetPackage, boolean mipushThaw) {
        try {
            Intent intent = new Intent(action).setPackage(targetPackage);
            if (mipushThaw) {
                intent.putExtra("pkgName", GMS_PACKAGE).putExtra("option", -1);
            }
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }
}
