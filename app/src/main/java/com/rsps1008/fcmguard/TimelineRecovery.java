package com.rsps1008.fcmguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.work.BackoffPolicy;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.Calendar;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Owns the persisted WorkManager schedule and the short-lived Shizuku binding. */
final class TimelineRecovery {
    private static final String WORK_NAME = "timeline-recovery-24h";
    static final String PREFS = "timeline_recovery";
    private static final String ENABLED = "enabled";
    private static final String MINUTE = "minute_of_day";
    static final String CONFIGURED_AT = "configured_at";
    private static final String LAST_DAY = "last_attempt_day";
    static final String RESULT = "last_result";
    static final String LAST_RUN_AT = "last_run_at";
    static final String LAST_LOG = "last_log";
    static final int NO_RESULT = -1;
    static final int RUNNING = -2;
    static final int UNAVAILABLE = -3;
    private static final long BIND_TIMEOUT_MS = 15_000;
    private static TimelineRecovery instance;

    interface Completion {
        void finish(int result);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private Attempt active;

    private TimelineRecovery(Context context) {
        appContext = context;
        prefs = preferences(context);
        args = new Shizuku.UserServiceArgs(new ComponentName(context, ShizukuTimelineService.class))
                .tag("fcmguard-timeline-v1").version(4).daemon(false).processNameSuffix("timeline");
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
        updateSchedule(context);
    }

    static void setTime(Context context, int hour, int minute) {
        preferences(context).edit().putInt(MINUTE, hour * 60 + minute)
                .putLong(CONFIGURED_AT, System.currentTimeMillis()).apply();
        if (isEnabled(context)) updateSchedule(context);
    }

    private static void updateSchedule(Context context) {
        if (isEnabled(context)) {
            enqueue(context, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE);
        } else {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME);
        }
    }

    static void ensureScheduled(Context context) {
        if (isEnabled(context)) enqueue(context, ExistingPeriodicWorkPolicy.KEEP);
    }

    private static void enqueue(Context context, ExistingPeriodicWorkPolicy policy) {
        Calendar next = Calendar.getInstance();
        long now = next.getTimeInMillis();
        int minute = minuteOfDay(context);
        next.set(Calendar.HOUR_OF_DAY, minute / 60);
        next.set(Calendar.MINUTE, minute % 60);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= now) next.add(Calendar.DAY_OF_YEAR, 1);

        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(TimelineRecoveryWorker.class, 24, TimeUnit.HOURS)
                .setInitialDelay(next.getTimeInMillis() - now, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
                .setInputData(new Data.Builder().putLong(CONFIGURED_AT,
                        preferences(context).getLong(CONFIGURED_AT, 0)).build())
                .build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, policy, request);
    }

    static Runnable runScheduled(Context context, long configuredAt, Completion completion) {
        return get(context).startAttempt(false, configuredAt, completion);
    }

    static void runManual(Context context) {
        get(context).startAttempt(true, 0, result -> {});
    }

    static void recordManualPermissionFailure(Context context) {
        TimelineRecovery recovery = get(context);
        if (recovery.active == null) {
            recovery.record(System.currentTimeMillis(), ShizukuTimelineService.FAILED,
                    "Shizuku is unavailable or permission was not granted.");
        }
    }

    private static TimelineRecovery get(Context context) {
        if (instance == null) instance = new TimelineRecovery(context.getApplicationContext());
        return instance;
    }

    static boolean isRunning() {
        return instance != null && instance.active != null
                && (instance.active.started || instance.active.manual);
    }

    private long eligibleDay(long configuredAt) {
        if (!prefs.getBoolean(ENABLED, false) || prefs.getLong(CONFIGURED_AT, 0) != configuredAt) return 0;
        Calendar now = Calendar.getInstance();
        long day = now.get(Calendar.YEAR) * 1000L + now.get(Calendar.DAY_OF_YEAR);
        return prefs.getLong(LAST_DAY, 0) == day ? 0 : day;
    }

    private Runnable startAttempt(boolean manual, long configuredAt, Completion completion) {
        if (!manual && eligibleDay(configuredAt) == 0) {
            completion.finish(NO_RESULT);
            return () -> {};
        }
        if (active != null || !ShizukuAutostartManager.hasPermission()) {
            if (active == null) {
                record(System.currentTimeMillis(), manual ? ShizukuTimelineService.FAILED : UNAVAILABLE,
                        "Shizuku is unavailable or permission was not granted.");
            }
            completion.finish(UNAVAILABLE);
            return () -> {};
        }
        Attempt attempt = new Attempt(manual, configuredAt, completion);
        active = attempt;
        if (manual) record(attempt.requestedAt, RUNNING, "");
        handler.postDelayed(attempt.timeout, BIND_TIMEOUT_MS);
        try {
            Shizuku.bindUserService(args, attempt);
        } catch (Throwable error) {
            finish(attempt, UNAVAILABLE, "Shizuku binding failed: " + error.getClass().getSimpleName());
        }
        return () -> {
            if (!attempt.started) finish(attempt, NO_RESULT, "");
        };
    }

    private void record(long time, int result, String log) {
        prefs.edit().putLong(LAST_RUN_AT, time).putInt(RESULT, result).putString(LAST_LOG, log).apply();
    }

    private void finish(Attempt attempt, int result, String log) {
        if (active != attempt) return;
        active = null;
        handler.removeCallbacks(attempt.timeout);
        handler.removeCallbacks(attempt.executionTimeout);
        if (result != NO_RESULT) {
            record(attempt.requestedAt, attempt.manual && result == UNAVAILABLE
                    ? ShizukuTimelineService.FAILED : result, log);
        }
        if (result == ShizukuTimelineService.COMPLETED && SettingsGuard.isProtectionEnabled(appContext)) {
            FcmReconnect.kick(appContext);
        }
        try {
            Shizuku.unbindUserService(args, attempt, true);
        } catch (Throwable ignored) { }
        attempt.completion.finish(result);
    }

    private final class Attempt implements ServiceConnection {
        private final boolean manual;
        private final long configuredAt;
        private final Completion completion;
        private final long requestedAt = System.currentTimeMillis();
        final Runnable timeout = () -> finish(this, UNAVAILABLE, "Timed out connecting to Shizuku.");
        final Runnable executionTimeout = () -> finish(this, ShizukuTimelineService.RESTORE_FAILED,
                "The Shizuku service did not return before the execution deadline.");
        private boolean started;

        Attempt(boolean manual, long configuredAt, Completion completion) {
            this.manual = manual;
            this.configuredAt = configuredAt;
            this.completion = completion;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (active != this || started) return;
            handler.removeCallbacks(timeout);
            long day = manual ? 0 : eligibleDay(configuredAt);
            if (!manual && day == 0) {
                finish(this, NO_RESULT, "");
                return;
            }
            if (!ShizukuAutostartManager.hasPermission()) {
                finish(this, UNAVAILABLE, "Shizuku disconnected or permission was revoked.");
                return;
            }
            started = true;
            handler.postDelayed(executionTimeout, ShizukuTimelineService.BINDER_TIMEOUT_MS);
            IShizukuTimelineService service = IShizukuTimelineService.Stub.asInterface(binder);
            new Thread(() -> {
                int result = ShizukuTimelineService.RESTORE_FAILED;
                String log = "Could not persist the execution record. No commands were started.";
                // Record the attempt before any system setting changes so a process restart cannot repeat it.
                SharedPreferences.Editor record = prefs.edit().putLong(LAST_RUN_AT, requestedAt)
                        .putString(LAST_LOG, "").putInt(RESULT, RUNNING);
                if (!manual) record.putLong(LAST_DAY, day);
                if (record.commit()) {
                    try {
                        String reply = service.recoverTimeline();
                        int separator = reply.indexOf('\n');
                        int code = Integer.parseInt(reply.substring(0, separator));
                        if (code < ShizukuTimelineService.COMPLETED || code > ShizukuTimelineService.RESTORE_FAILED) {
                            throw new IllegalArgumentException("Invalid status");
                        }
                        result = code;
                        log = reply.substring(separator + 1).trim();
                    } catch (Throwable error) {
                        log = "Shizuku execution failed: " + error.getClass().getSimpleName();
                    }
                } else {
                    result = ShizukuTimelineService.FAILED;
                }
                int outcome = result;
                String diagnostic = log;
                handler.post(() -> finish(this, outcome, diagnostic));
            }, "fcmguard-timeline").start();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (!started) finish(this, UNAVAILABLE, "Shizuku disconnected before execution.");
            // An ongoing command may still be restoring density. Let its binder call finish.
        }
    }
}
