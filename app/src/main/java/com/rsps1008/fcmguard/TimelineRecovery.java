package com.rsps1008.fcmguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Calendar;

import rikka.shizuku.Shizuku;

/** Checks the daily local-time schedule when GuardService is already running. */
final class TimelineRecovery {
    static final String PREFS = "timeline_recovery";
    private static final String ENABLED = "enabled";
    private static final String MINUTE = "minute_of_day";
    private static final String CONFIGURED_AT = "configured_at";
    private static final String LAST_DAY = "last_attempt_day";
    static final String RESULT = "last_result";
    static final int NO_RESULT = -1;
    static final int RUNNING = -2;
    static final int UNAVAILABLE = -3;
    private static final long BIND_TIMEOUT_MS = 15_000;
    private static final long BIND_RETRY_MS = 30 * 60_000L;
    private static TimelineRecovery instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private Attempt active;
    private long retryAfter;

    private TimelineRecovery(Context context) {
        appContext = context;
        prefs = preferences(context);
        args = new Shizuku.UserServiceArgs(new ComponentName(context, ShizukuTimelineService.class))
                .tag("fcmguard-timeline-v1").version(2).daemon(false).processNameSuffix("timeline");
        try {
            Shizuku.addBinderReceivedListener(() -> handler.post(this::onShizukuAvailable));
        } catch (Throwable ignored) {
            // The regular schedule checks can still retry when Shizuku is available.
        }
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    static int minuteOfDay(Context context) {
        return preferences(context).getInt(MINUTE, 3 * 60);
    }

    static void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled)
                .putLong(CONFIGURED_AT, System.currentTimeMillis()).apply();
        resetRetryForConfiguration();
    }

    static void setTime(Context context, int hour, int minute) {
        preferences(context).edit().putInt(MINUTE, hour * 60 + minute)
                .putLong(CONFIGURED_AT, System.currentTimeMillis()).apply();
        resetRetryForConfiguration();
    }

    private static void resetRetryForConfiguration() {
        if (instance == null) return;
        instance.retryAfter = 0;
        Attempt attempt = instance.active;
        if (attempt != null && !attempt.started) instance.finish(attempt, NO_RESULT);
    }

    static void onShizukuPermissionGranted() {
        if (instance != null) instance.onShizukuAvailable();
    }

    private void onShizukuAvailable() {
        retryAfter = 0;
        checkDue();
    }

    static void check(Context context) {
        if (!isEnabled(context)) return;
        if (instance == null) instance = new TimelineRecovery(context.getApplicationContext());
        instance.checkDue();
    }

    static boolean isRunning() {
        return instance != null && instance.active != null && instance.active.started;
    }

    private long dueDay() {
        if (!prefs.getBoolean(ENABLED, false)) return 0;
        Calendar now = Calendar.getInstance();
        long day = now.get(Calendar.YEAR) * 1000L + now.get(Calendar.DAY_OF_YEAR);
        if (prefs.getLong(LAST_DAY, 0) == day) return 0;

        int minute = prefs.getInt(MINUTE, 3 * 60);
        Calendar due = (Calendar) now.clone();
        due.set(Calendar.HOUR_OF_DAY, minute / 60);
        due.set(Calendar.MINUTE, minute % 60);
        due.set(Calendar.SECOND, 0);
        due.set(Calendar.MILLISECOND, 0);
        long dueAt = due.getTimeInMillis();
        return dueAt <= now.getTimeInMillis() && dueAt > prefs.getLong(CONFIGURED_AT, 0) ? day : 0;
    }

    private void checkDue() {
        if (active != null || SystemClock.elapsedRealtime() < retryAfter || dueDay() == 0) return;
        if (!ShizukuAutostartManager.hasPermission()) {
            prefs.edit().putInt(RESULT, UNAVAILABLE).apply();
            return;
        }
        Attempt attempt = new Attempt();
        active = attempt;
        handler.postDelayed(attempt.timeout, BIND_TIMEOUT_MS);
        try {
            Shizuku.bindUserService(args, attempt);
        } catch (Throwable ignored) {
            finish(attempt, UNAVAILABLE);
        }
    }

    private void finish(Attempt attempt, int result) {
        if (active != attempt) return;
        active = null;
        handler.removeCallbacks(attempt.timeout);
        handler.removeCallbacks(attempt.executionTimeout);
        if (result != NO_RESULT) prefs.edit().putInt(RESULT, result).apply();
        if (result == UNAVAILABLE) retryAfter = SystemClock.elapsedRealtime() + BIND_RETRY_MS;
        if (result == ShizukuTimelineService.COMPLETED && SettingsGuard.isProtectionEnabled(appContext)) {
            FcmReconnect.kick(appContext);
        }
        try {
            Shizuku.unbindUserService(args, attempt, true);
        } catch (Throwable ignored) { }
    }

    private final class Attempt implements ServiceConnection {
        final Runnable timeout = () -> finish(this, UNAVAILABLE);
        final Runnable executionTimeout = () -> finish(this, ShizukuTimelineService.RESTORE_FAILED);
        private boolean started;

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (active != this || started) return;
            handler.removeCallbacks(timeout);
            long day = dueDay();
            if (day == 0 || !ShizukuAutostartManager.hasPermission()) {
                finish(this, day == 0 ? NO_RESULT : UNAVAILABLE);
                return;
            }
            started = true;
            handler.postDelayed(executionTimeout, ShizukuTimelineService.BINDER_TIMEOUT_MS);
            IShizukuTimelineService service = IShizukuTimelineService.Stub.asInterface(binder);
            new Thread(() -> {
                int result = ShizukuTimelineService.RESTORE_FAILED;
                // Record the attempt before any system setting changes so a process restart cannot repeat it.
                if (prefs.edit().putLong(LAST_DAY, day).putInt(RESULT, RUNNING).commit()) {
                    try {
                        result = service.recoverTimeline();
                    } catch (Throwable ignored) { }
                }
                int outcome = result;
                handler.post(() -> finish(this, outcome));
            }, "fcmguard-timeline").start();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (!started) finish(this, UNAVAILABLE);
            // An ongoing command may still be restoring density. Let its binder call finish.
        }
    }
}
