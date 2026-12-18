package com.rsps1008.fcmguard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.app.KeyguardManager;

import rikka.shizuku.Shizuku;

/** Best-effort comparison of the GMS main process, sampled by GuardService. */
final class TimelineRestartMonitor {
    private static final String ENABLED = "restart_monitor_enabled";
    private static final String BASELINE = "restart_monitor_baseline";
    private static final String BASELINE_RUN = "restart_monitor_run";
    private static final String SCANNED_AT = "restart_monitor_scanned_at";
    private static final String CHANNEL = "timeline_restart_events";
    private static boolean checking;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static boolean isEnabled(Context c) {
        return TimelineRecovery.preferences(c).getBoolean(ENABLED, false);
    }

    static boolean isPending(Context c) {
        return TimelineRecovery.preferences(c).getBoolean(PENDING, false);
    }

    static void setEnabled(Context c, boolean enabled) {
        TimelineRecovery.preferences(c).edit().putBoolean(ENABLED, enabled)
                .remove(BASELINE).remove(BASELINE_RUN).remove(BASELINE_TIME).remove(SCANNED_AT)
                .remove(PENDING).remove(LAST_AUTO_FAILURE).remove(NOTIFIED).apply();
        if (enabled) ensureChannel(c);
        else cancelNotification(c);
    }

    private static final String BASELINE_TIME = "restart_monitor_exit_baseline";
    private static final String PENDING = "restart_monitor_pending";
    private static final String LAST_AUTO_FAILURE = "restart_monitor_auto_failure";
    private static final String NOTIFIED = "restart_monitor_pending_notified";

    static boolean isIdle(Context c) {
        PowerManager power = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        return power != null && keyguard != null && (!power.isInteractive() || keyguard.isKeyguardLocked());
    }

    static void check(Context context) {
        Context c = context.getApplicationContext();
        if (!isEnabled(c) || checking || TimelineRecovery.isRunning() || TimelineAccessibilityService.isRepairRunning()) return;
        if (TimelineRecovery.preferences(c).getBoolean(PENDING, false)) {
            if (ShizukuAutostartManager.hasPermission() && isIdle(c)) attemptPending(c);
            else notifyPending(c);
            return;
        }
        if (ShizukuAutostartManager.hasPermission()) {
            checkWithShizuku(c);
            return;
        }
        checkExitRecords(c);
    }

    private static void checkExitRecords(Context c) {
        if (!isEnabled(c) || checking || TimelineRecovery.isRunning() || TimelineAccessibilityService.isRepairRunning()) return;
        if (Build.VERSION.SDK_INT < 30 || c.checkSelfPermission("android.permission.DUMP")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        checking = true;
        final long scanStarted = System.currentTimeMillis();
        new Thread(() -> {
            long latest = 0;
            boolean read = false;
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                java.util.List<android.app.ApplicationExitInfo> exits = am == null ? null
                        : am.getHistoricalProcessExitReasons("com.google.android.gms", 0, 0);
                if (exits == null) throw new IllegalStateException("Exit records unavailable");
                for (android.app.ApplicationExitInfo info : exits) {
                    if (info == null) continue;
                    if ("com.google.android.gms".equals(info.getProcessName())) latest = Math.max(latest, info.getTimestamp());
                }
                read = true;
            } catch (Throwable ignored) { }
            final long found = latest;
            final boolean success = read;
            MAIN.post(() -> {
                checking = false;
                if (!success || !isEnabled(c) || TimelineRecovery.isRunning() || TimelineAccessibilityService.isRepairRunning()) return;
                SharedPreferences prefs = TimelineRecovery.preferences(c);
                long baseline = prefs.contains(BASELINE_TIME)
                        ? prefs.getLong(BASELINE_TIME, 0) : prefs.getLong(SCANNED_AT, 0);
                long ownRun = Math.max(prefs.getLong(TimelineRecovery.LAST_RUN_AT, 0),
                        prefs.getLong(TimelineRecovery.LAST_FINISHED_AT, 0));
                boolean pending = TimelineMonitorPolicy.shouldMarkPending(prefs.getBoolean(PENDING, false), baseline, found, ownRun);
                prefs.edit().putLong(BASELINE_TIME, scanStarted).putBoolean(PENDING, pending).apply();
                if (pending) notifyPending(c);
            });
        }, "gms-exit-monitor").start();
    }

    private static void attemptPending(Context c) {
        long failedAt = TimelineRecovery.preferences(c).getLong(LAST_AUTO_FAILURE, 0);
        long now = System.currentTimeMillis();
        if (TimelineMonitorPolicy.inRetryCooldown(failedAt, now)) return;
        TimelineRecovery.runDetected(c, result -> {
            if (result == TimelineRecovery.NO_RESULT || result == TimelineRecovery.BUSY) {
                notifyPending(c);
                return;
            }
            if (result == ShizukuTimelineService.COMPLETED) {
                TimelineRecovery.preferences(c).edit().putBoolean(PENDING, false).remove(LAST_AUTO_FAILURE)
                        .remove(BASELINE).remove(BASELINE_RUN).remove(NOTIFIED)
                        .putLong(BASELINE_TIME, System.currentTimeMillis())
                        .putLong(SCANNED_AT, System.currentTimeMillis())
                        .putLong("restart_monitor_last_run", System.currentTimeMillis()).apply();
            } else {
                TimelineRecovery.preferences(c).edit().putLong(LAST_AUTO_FAILURE, System.currentTimeMillis()).apply();
                if (result == TimelineRecovery.UNAVAILABLE) { notifyPending(c); return; }
                TimelineRecovery.preferences(c).edit().remove(NOTIFIED).apply();
                notifyPending(c);
                return;
            }
            notifyResult(c, result);
        });
    }

    private static void checkWithShizuku(Context context) {
        Context c = context.getApplicationContext();
        if (isEnabled(c)) ensureChannel(c);
        if (!isEnabled(c) || checking || TimelineRecovery.isRunning()
                || !ShizukuAutostartManager.hasPermission()) return;
        checking = true;
        final long scanStarted = System.currentTimeMillis();
        Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                new ComponentName(c, ShizukuTimelineService.class))
                .tag("fcmguard-gms-monitor-v1").version(1).daemon(false)
                .processNameSuffix("gms-monitor");
        final class Probe implements ServiceConnection {
            boolean done;
            final Runnable timeout = () -> finish(null);
            void finish(String identity) {
                if (done) return;
                done = true;
                MAIN.removeCallbacks(timeout);
                checking = false;
                try { Shizuku.unbindUserService(args, this, true); } catch (Throwable ignored) {}
                if (!isEnabled(c) || TimelineRecovery.isRunning()) return;
                if (identity == null) { checkExitRecords(c); return; }
                SharedPreferences prefs = TimelineRecovery.preferences(c);
                String old = prefs.getString(BASELINE, "");
                long run = prefs.getLong(TimelineRecovery.LAST_RUN_AT, 0);
                long oldRun = prefs.getLong(BASELINE_RUN, -1);
                if (!prefs.edit().putString(BASELINE, identity).putLong(BASELINE_RUN, run)
                        .putLong(SCANNED_AT, scanStarted).putLong(BASELINE_TIME, scanStarted).commit()) return;
                int separator = identity.indexOf(':');
                if (old.isEmpty() || separator < 0 || !old.startsWith(identity.substring(0, separator + 1))
                        || old.equals(identity) || oldRun != run) return;
                prefs.edit().putBoolean(PENDING, true).apply();
                attemptPending(c);
            }
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                if (done) return;
                IShizukuTimelineService service = IShizukuTimelineService.Stub.asInterface(binder);
                new Thread(() -> {
                    String id = null;
                    try { id = identity(service.readGmsProcess()); } catch (Throwable ignored) {}
                    String result = id;
                    MAIN.post(() -> finish(result));
                }, "gms-process-probe").start();
            }
            @Override public void onServiceDisconnected(ComponentName name) { finish(null); }
        }
        Probe probe = new Probe();
        MAIN.postDelayed(probe.timeout, 15_000);
        try { Shizuku.bindUserService(args, probe); } catch (Throwable e) { probe.finish(null); }
    }

    static String lastProcessStart(Context c) {
        String value = TimelineRecovery.preferences(c).getString(BASELINE, "");
        String[] parts = value.split(":");
        if (parts.length != 3) return "";
        try {
            long bootEpoch = Long.parseLong(parts[1]);
            long ticks = Long.parseLong(parts[2]);
            long startEpoch = bootEpoch + ticks / 100L;
            java.util.Date date = new java.util.Date(startEpoch * 1000L);
            return android.text.format.DateFormat.getDateFormat(c).format(date) + " "
                    + android.text.format.DateFormat.getTimeFormat(c).format(date);
        } catch (NumberFormatException ignored) { return ""; }
    }

    private static String identity(String raw) {
        if (raw == null) return null;
        int newline = raw.indexOf('\n');
        int secondNewline = raw.indexOf('\n', newline + 1);
        int close = raw.lastIndexOf(')');
        if (newline < 0 || secondNewline < 0 || close < secondNewline) return null;
        String boot = raw.substring(0, newline).trim();
        String bootEpoch = raw.substring(newline + 1, secondNewline).trim();
        String[] fields = raw.substring(close + 1).trim().split("\\s+");
        // /proc/PID/stat field 22 is starttime; the first field here is field 3.
        if (!boot.matches("[0-9a-fA-F-]{36}") || !bootEpoch.matches("[0-9]+") || fields.length < 20
                || !fields[19].matches("[0-9]+")) return null;
        return boot + ":" + bootEpoch + ":" + fields[19];
    }

    static final String ACTION_REPAIR = "com.rsps1008.fcmguard.TIMELINE_REPAIR";
    static final String ACTION_IGNORE = "com.rsps1008.fcmguard.TIMELINE_IGNORE";

    static void ignore(Context c) {
        TimelineRecovery.preferences(c).edit().putBoolean(PENDING, false)
                .remove(LAST_AUTO_FAILURE).remove(BASELINE).remove(BASELINE_RUN).remove(NOTIFIED).apply();
        cancelNotification(c);
    }

    static void manualCompleted(Context c) {
        if (!TimelineRecovery.preferences(c).getBoolean(PENDING, false)) return;
        ignore(c);
        TimelineRecovery.preferences(c).edit().putLong("restart_monitor_last_run", System.currentTimeMillis())
                .putLong(BASELINE_TIME, System.currentTimeMillis()).apply();
    }

    private static void cancelNotification(Context c) {
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(427);
    }

    static void accessibilityCompleted(Context c, boolean fromNotification) {
        TimelineRecovery.preferences(c).edit().putBoolean(PENDING, false)
                .remove(LAST_AUTO_FAILURE).remove(BASELINE).remove(BASELINE_RUN).remove(NOTIFIED)
                .putLong(BASELINE_TIME, System.currentTimeMillis())
                .putLong(TimelineRecovery.LAST_FINISHED_AT, System.currentTimeMillis())
                .putLong(SCANNED_AT, System.currentTimeMillis())
                .putLong("restart_monitor_last_run", System.currentTimeMillis()).apply();
        if (fromNotification) notifyResult(c, ShizukuTimelineService.COMPLETED);
        else {
            NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(427);
            android.widget.Toast.makeText(c, R.string.timeline_accessibility_done, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private static void notifyPending(Context c) {
        SharedPreferences prefs = TimelineRecovery.preferences(c);
        if (prefs.getBoolean(NOTIFIED, false)) return;
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            ensureChannel(c);
            if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) return;
            if (Build.VERSION.SDK_INT >= 26 && (manager.getNotificationChannel(CHANNEL) == null
                    || manager.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE)) return;
            Intent intent = new Intent(c, MainActivity.class);
            PendingIntent pending = PendingIntent.getActivity(c, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            Intent repairIntent = new Intent(c, MainActivity.class).setAction(ACTION_REPAIR);
            PendingIntent repair = PendingIntent.getActivity(c, 428, repairIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent ignoreIntent = new Intent(c, TimelineNotificationReceiver.class).setAction(ACTION_IGNORE);
            PendingIntent ignore = PendingIntent.getBroadcast(c, 429, ignoreIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            manager.notify(427, builder.setSmallIcon(R.drawable.app_icon)
                    .setContentTitle(c.getString(R.string.timeline_restart_channel))
                    .setContentText(c.getString(R.string.timeline_restart_pending))
                    .addAction(0, c.getString(R.string.timeline_notification_repair), repair)
                    .addAction(0, c.getString(R.string.timeline_notification_ignore), ignore)
                    .setContentIntent(pending).build());
            prefs.edit().putBoolean(NOTIFIED, true).apply();
        } catch (Throwable ignored) { }
    }

    private static void notifyResult(Context c, int result) {
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            ensureChannel(c);
            Intent intent = new Intent(c, MainActivity.class);
            PendingIntent pending = PendingIntent.getActivity(c, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            manager.notify(427, builder.setSmallIcon(R.drawable.app_icon)
                    .setContentTitle(c.getString(R.string.timeline_restart_channel))
                    .setContentText(c.getString(result == ShizukuTimelineService.COMPLETED
                            ? R.string.timeline_restart_success : R.string.timeline_restart_failed))
                    .setAutoCancel(true).setContentIntent(pending).build());
        } catch (Throwable ignored) { }
    }

    private static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            String title = c.getString(R.string.timeline_restart_channel);
            String group = "timeline_recovery_group";
            manager.createNotificationChannelGroup(new NotificationChannelGroup(group, title));
            NotificationChannel channel = new NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_DEFAULT);
            channel.setGroup(group);
            manager.createNotificationChannel(channel);
        } catch (Throwable ignored) { }
    }
}
