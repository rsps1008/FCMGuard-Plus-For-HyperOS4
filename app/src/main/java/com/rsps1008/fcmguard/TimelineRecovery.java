package com.rsps1008.fcmguard;

import android.content.ComponentName;
import android.content.Context;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.work.BackoffPolicy;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Owns the persisted WorkManager schedule and the short-lived Shizuku binding. */
final class TimelineRecovery {
    private static final String WORK_NAME = "timeline-recovery-24h";
    static final String PREFS = "timeline_recovery";
    private static final String ENABLED = "enabled";
    private static final String MINUTE = "minute_of_day";
    private static final String ASSISTANT_SWITCH_ENABLED = "assistant_switch_enabled";
    private static final String ACCESSIBILITY_DISABLE_AFTER_USE = "accessibility_disable_after_use";
    private static final String ASSISTANT_PACKAGE = "assistant_package";
    static final String DEFAULT_ASSISTANT_PACKAGE = "com.openai.chatgpt";
    static final String GOOGLE_ASSISTANT_PACKAGE = "com.google.android.googlequicksearchbox";
    static final String CONFIGURED_AT = "configured_at";
    static final String LAST_DAY = "last_attempt_day";
    static final String RESULT = "last_result";
    static final String LAST_RUN_AT = "last_run_at";
    static final String LAST_FINISHED_AT = "last_finished_at";
    static final String LAST_LOG = "last_log";
    private static final String DENSITY_SNAPSHOT = "shizuku_density_snapshot";
    static final String ACTION_RESTORE_DENSITY = "com.rsps1008.fcmguard.RESTORE_SHIZUKU_DENSITY";
    private static final int DENSITY_NOTIFICATION = 431;
    static final int NO_RESULT = -1;
    static final int RUNNING = -2;
    static final int UNAVAILABLE = -3;
    static final int BUSY = -4;
    private static final long BIND_TIMEOUT_MS = 15_000;
    private static volatile TimelineRecovery instance;

    static final class AssistantOption {
        final String packageName;
        final String label;

        AssistantOption(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }
    }

    interface Completion {
        void finish(int result);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private volatile Attempt active;

    private TimelineRecovery(Context context) {
        appContext = context;
        prefs = preferences(context);
        args = new Shizuku.UserServiceArgs(new ComponentName(context, ShizukuTimelineService.class))
                .tag("fcmguard-timeline-v3").version(8).daemon(false).processNameSuffix("timeline");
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

    static boolean isAssistantSwitchEnabled(Context context) {
        return preferences(context).getBoolean(ASSISTANT_SWITCH_ENABLED, true);
    }

    static boolean shouldDisableAccessibilityAfterUse(Context context) {
        return preferences(context).getBoolean(ACCESSIBILITY_DISABLE_AFTER_USE, false);
    }

    static void setDisableAccessibilityAfterUse(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ACCESSIBILITY_DISABLE_AFTER_USE, enabled).apply();
    }

    static void setAssistantSwitchEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ASSISTANT_SWITCH_ENABLED, enabled).apply();
    }

    static String assistantPackage(Context context) {
        String configured = preferences(context).getString(ASSISTANT_PACKAGE, DEFAULT_ASSISTANT_PACKAGE);
        return normalizeAssistantPackage(configured);
    }

    static void setAssistantPackage(Context context, String packageName) {
        if (ShizukuTimelineService.isValidAssistantPackage(packageName)) {
            preferences(context).edit().putString(ASSISTANT_PACKAGE, packageName.trim()).apply();
        }
    }

    static String normalizeAssistantPackage(String configured) {
        if (ShizukuTimelineService.isValidAssistantPackage(configured)) {
            return configured.trim();
        }
        return DEFAULT_ASSISTANT_PACKAGE;
    }

    static String resolveAssistantDisplayLabel(Context context, String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            if (label != null && !label.toString().trim().isEmpty()) {
                return label.toString().trim();
            }
        } catch (Throwable ignored) {}
        if (DEFAULT_ASSISTANT_PACKAGE.equals(packageName)) return "ChatGPT";
        return packageName;
    }

    /** Discovers installed non-Google digital assistant candidates using narrow intent visibility. */
    static List<AssistantOption> findInstalledAssistants(Context context) {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PackageManager.MATCH_ALL : 0;
        Set<String> candidates = new LinkedHashSet<>();

        try {
            List<ResolveInfo> activities = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_ASSIST), flags);
            if (activities != null) {
                for (ResolveInfo resolveInfo : activities) {
                    ActivityInfo info = resolveInfo.activityInfo;
                    if (info != null && info.packageName != null && info.enabled
                            && info.applicationInfo != null && info.applicationInfo.enabled) {
                        candidates.add(info.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            List<ResolveInfo> services = pm.queryIntentServices(
                    new Intent("android.service.voice.VoiceInteractionService"), flags);
            if (services != null) {
                for (ResolveInfo resolveInfo : services) {
                    ServiceInfo info = resolveInfo.serviceInfo;
                    if (info != null && info.packageName != null && info.enabled
                            && info.applicationInfo != null && info.applicationInfo.enabled) {
                        candidates.add(info.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}

        String selfPackage = context.getPackageName();
        List<AssistantOption> options = new ArrayList<>();
        for (String packageName : candidates) {
            if (!ShizukuTimelineService.isValidAssistantPackage(packageName)
                    || packageName.equals(selfPackage)
                    || "com.google.android.gms".equals(packageName)) {
                continue;
            }
            try {
                ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
                if (!appInfo.enabled) continue;
                CharSequence labelCs = pm.getApplicationLabel(appInfo);
                String label = labelCs == null ? packageName : labelCs.toString().trim();
                if (label.isEmpty()) label = packageName;
                options.add(new AssistantOption(packageName, label));
            } catch (Throwable ignored) {}
        }

        Collections.sort(options, (a, b) -> {
            if (DEFAULT_ASSISTANT_PACKAGE.equals(a.packageName) && !DEFAULT_ASSISTANT_PACKAGE.equals(b.packageName)) {
                return -1;
            }
            if (!DEFAULT_ASSISTANT_PACKAGE.equals(a.packageName) && DEFAULT_ASSISTANT_PACKAGE.equals(b.packageName)) {
                return 1;
            }
            int byLabel = a.label.toLowerCase(Locale.ROOT).compareTo(b.label.toLowerCase(Locale.ROOT));
            return byLabel != 0 ? byLabel : a.packageName.compareTo(b.packageName);
        });
        return options;
    }

    static void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled)
                .putLong(CONFIGURED_AT, System.currentTimeMillis()).apply();
        updateSchedule(context);
    }

    static void setTime(Context context, int hour, int minute) {
        // Clear LAST_DAY when the user explicitly selects a schedule time so a newly
        // chosen later time on the same day can still run today even if an earlier slot ran.
        applyTimeChange(preferences(context), hour, minute, System.currentTimeMillis());
        if (isEnabled(context)) updateSchedule(context);
    }

    static void applyTimeChange(SharedPreferences prefs, int hour, int minute, long nowMillis) {
        prefs.edit().putInt(MINUTE, hour * 60 + minute)
                .putLong(CONFIGURED_AT, nowMillis)
                .remove(LAST_DAY)
                .apply();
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
        return get(context).startAttempt(false, false, false, false, configuredAt, completion);
    }

    static void runManual(Context context) {
        Context app = context.getApplicationContext();
        get(context).startAttempt(true, false, false, false, 0, result -> {
            if (result == ShizukuTimelineService.COMPLETED) TimelineRestartMonitor.manualCompleted(app);
        });
    }

    static void runDetected(Context context, Completion completion) {
        get(context).startAttempt(true, false, true, false, 0, completion);
    }

    static void runAssistantRepair(Context context, Completion completion) {
        get(context).startAttempt(true, true, false, false, 0, completion);
    }

    static boolean hasPendingDensity(Context context) {
        return preferences(context).contains(DENSITY_SNAPSHOT);
    }

    static void restoreDensity(Context context, Completion completion) {
        get(context).startAttempt(true, false, false, true, 0, completion);
    }

    static void recordManualPermissionFailure(Context context) {
        TimelineRecovery recovery = get(context);
        if (recovery.active == null) {
            recovery.record(System.currentTimeMillis(), ShizukuTimelineService.FAILED,
                    recovery.appContext.getString(R.string.timeline_recovery_shizuku));
        }
    }

    private static synchronized TimelineRecovery get(Context context) {
        if (instance == null) instance = new TimelineRecovery(context.getApplicationContext());
        return instance;
    }

    static boolean isRunning() {
        return instance != null && instance.active != null
                && (instance.active.started || instance.active.manual);
    }

    static boolean isBusy() {
        return instance != null && instance.active != null;
    }

    static boolean hasTimedOutRecovery() {
        Attempt attempt = instance == null ? null : instance.active;
        return attempt != null && attempt.timedOut && !attempt.assistantOnly;
    }

    private long eligibleDay(long configuredAt) {
        if (!prefs.getBoolean(ENABLED, false) || prefs.getLong(CONFIGURED_AT, 0) != configuredAt) return 0;
        Calendar now = Calendar.getInstance();
        long day = now.get(Calendar.YEAR) * 1000L + now.get(Calendar.DAY_OF_YEAR);
        return prefs.getLong(LAST_DAY, 0) == day ? 0 : day;
    }

    private synchronized Runnable startAttempt(boolean manual, boolean assistantOnly, boolean requireIdle,
            boolean densityOnly, long configuredAt, Completion completion) {
        if (!manual && eligibleDay(configuredAt) == 0) {
            completion.finish(NO_RESULT);
            return () -> {};
        }
        if (densityOnly && !hasPendingDensity(appContext)) {
            completion.finish(NO_RESULT);
            return () -> {};
        }
        if (active != null || TimelineAccessibilityService.isRepairRunning()) {
            completion.finish(BUSY);
            return () -> {};
        }
        if (!densityOnly && !assistantOnly && (hasPendingDensity(appContext)
                || TimelineDisplayDensity.hasPending(appContext))) {
            record(System.currentTimeMillis(), ShizukuTimelineService.RESTORE_FAILED,
                    appContext.getString(R.string.timeline_recovery_restore_failed));
            completion.finish(ShizukuTimelineService.RESTORE_FAILED);
            return () -> {};
        }
        if (!ShizukuAutostartManager.hasPermission()) {
            if (!assistantOnly && !densityOnly) {
                record(System.currentTimeMillis(), manual ? ShizukuTimelineService.FAILED : UNAVAILABLE,
                        appContext.getString(R.string.timeline_recovery_shizuku));
            }
            completion.finish(UNAVAILABLE);
            return () -> {};
        }
        if (requireIdle && !TimelineRestartMonitor.isIdle(appContext)) {
            completion.finish(NO_RESULT);
            return () -> {};
        }
        Attempt attempt = new Attempt(manual, assistantOnly, requireIdle, densityOnly, configuredAt, completion);
        active = attempt;
        if (manual && !assistantOnly && !requireIdle && !densityOnly) record(attempt.requestedAt, RUNNING, "");
        handler.postDelayed(attempt.timeout, BIND_TIMEOUT_MS);
        try {
            Shizuku.bindUserService(args, attempt);
        } catch (Throwable error) {
            finish(attempt, UNAVAILABLE, appContext.getString(R.string.timeline_recovery_binding_failed,
                    error.getClass().getSimpleName()));
        }
        return () -> {
            if (!attempt.started) finish(attempt, NO_RESULT, "");
        };
    }

    private void record(long time, int result, String log) {
        prefs.edit().putLong(LAST_RUN_AT, time).putInt(RESULT, result).putString(LAST_LOG, log).apply();
    }

    private synchronized void finish(Attempt attempt, int result, String log) {
        if (active != attempt) return;
        active = null;
        handler.removeCallbacks(attempt.timeout);
        handler.removeCallbacks(attempt.executionTimeout);
        if (attempt.started && !attempt.assistantOnly && !attempt.densityOnly && result != NO_RESULT) {
            prefs.edit().putLong(LAST_FINISHED_AT, System.currentTimeMillis()).apply();
        }
        if (result != NO_RESULT && !attempt.assistantOnly && !attempt.densityOnly) {
            record(attempt.requestedAt, attempt.manual && result == UNAVAILABLE
                    ? ShizukuTimelineService.FAILED : result, log);
        }
        if (!attempt.assistantOnly && !attempt.densityOnly && result == ShizukuTimelineService.COMPLETED
                && SettingsGuard.isProtectionEnabled(appContext)) {
            FcmReconnect.kick(appContext);
        }
        try {
            // A failed restore may still be running in the service process.
            Shizuku.unbindUserService(args, attempt, !attempt.started
                    || result != ShizukuTimelineService.RESTORE_FAILED);
        } catch (Throwable ignored) { }
        if (hasPendingDensity(appContext)) notifyDensityRequired(appContext);
        else cancelDensityNotification(appContext);
        if (!attempt.timedOut) attempt.completion.finish(result);
    }

    private synchronized void executionTimedOut(Attempt attempt) {
        if (active != attempt || attempt.timedOut) return;
        attempt.timedOut = true;
        if (!attempt.assistantOnly) {
            record(attempt.requestedAt, ShizukuTimelineService.RESTORE_FAILED,
                    appContext.getString(R.string.timeline_recovery_restore_failed));
        }
        if (hasPendingDensity(appContext)) notifyDensityRequired(appContext);
        // Keep the binding and active attempt until the binder call returns. Killing the
        // service here could interrupt its density restoration trap.
        attempt.completion.finish(ShizukuTimelineService.RESTORE_FAILED);
    }

    private static void cancelDensityNotification(Context c) {
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(DENSITY_NOTIFICATION);
    }

    private static void notifyDensityRequired(Context c) {
        NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            String channel = "timeline_density_restore";
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(new NotificationChannel(channel,
                    c.getString(R.string.timeline_restore_density), NotificationManager.IMPORTANCE_DEFAULT));
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(c, channel) : new Notification.Builder(c);
            PendingIntent retry = PendingIntent.getActivity(c, DENSITY_NOTIFICATION,
                    new Intent(c, MainActivity.class).setAction(ACTION_RESTORE_DENSITY),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            manager.notify(DENSITY_NOTIFICATION, builder.setSmallIcon(R.drawable.app_icon)
                    .setContentTitle(c.getString(R.string.timeline_restore_density))
                    .setContentText(c.getString(R.string.timeline_recovery_restore_failed))
                    .setContentIntent(retry).setOngoing(true).build());
        } catch (Throwable ignored) { }
    }

    private final class Attempt implements ServiceConnection {
        private final boolean manual;
        private final boolean assistantOnly;
        private final boolean requireIdle;
        private final boolean densityOnly;
        private final long configuredAt;
        private final Completion completion;
        private final long requestedAt = System.currentTimeMillis();
        final Runnable timeout = () -> finish(this, UNAVAILABLE, appContext.getString(R.string.timeline_recovery_shizuku));
        final Runnable executionTimeout = () -> executionTimedOut(this);
        private volatile boolean started;
        private volatile boolean timedOut;

        Attempt(boolean manual, boolean assistantOnly, boolean requireIdle, boolean densityOnly,
                long configuredAt, Completion completion) {
            this.manual = manual;
            this.assistantOnly = assistantOnly;
            this.requireIdle = requireIdle;
            this.densityOnly = densityOnly;
            this.configuredAt = configuredAt;
            this.completion = completion;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (active != this || started) return;
            handler.removeCallbacks(timeout);
            if (requireIdle && !TimelineRestartMonitor.isIdle(appContext)) {
                finish(this, NO_RESULT, "");
                return;
            }
            long day = manual ? 0 : eligibleDay(configuredAt);
            if (!manual && day == 0) {
                finish(this, NO_RESULT, "");
                return;
            }
            if (!ShizukuAutostartManager.hasPermission()) {
                finish(this, UNAVAILABLE, appContext.getString(R.string.timeline_recovery_shizuku));
                return;
            }
            started = true;
            if (requireIdle) record(requestedAt, RUNNING, "");
            handler.postDelayed(executionTimeout, ShizukuTimelineService.BINDER_TIMEOUT_MS);
            IShizukuTimelineService service = IShizukuTimelineService.Stub.asInterface(binder);
            new Thread(() -> {
                int result = ShizukuTimelineService.RESTORE_FAILED;
                String log = appContext.getString(R.string.timeline_recovery_record_failed);
                // Record the attempt before any system setting changes so a process restart cannot repeat it.
                SharedPreferences.Editor record = prefs.edit().putLong(LAST_RUN_AT, requestedAt)
                        .putString(LAST_LOG, "").putInt(RESULT, RUNNING);
                if (!manual) record.putLong(LAST_DAY, day);
                if (assistantOnly || densityOnly || record.commit()) {
                    try {
                        if (densityOnly) {
                            String snapshot = prefs.getString(DENSITY_SNAPSHOT, null);
                            if (DisplayDensitySnapshot.valid(snapshot) && service.restoreDisplayDensity(snapshot)
                                    && prefs.edit().remove(DENSITY_SNAPSHOT).remove(RESULT).commit()) {
                                result = ShizukuTimelineService.COMPLETED;
                                log = "";
                            } else {
                                log = appContext.getString(R.string.timeline_recovery_restore_failed);
                            }
                        } else {
                            String snapshot = assistantOnly ? null : service.readDisplayDensity();
                            if (!assistantOnly && (!DisplayDensitySnapshot.valid(snapshot)
                                    || !prefs.edit().putString(DENSITY_SNAPSHOT, snapshot).commit())) {
                                result = ShizukuTimelineService.FAILED;
                                log = appContext.getString(R.string.timeline_recovery_record_failed);
                            } else {
                                String assistantPkg = assistantPackage(appContext);
                                String reply = assistantOnly ? service.repairAssistant(assistantPkg)
                                        : service.recoverTimeline(isAssistantSwitchEnabled(appContext), assistantPkg);
                                int separator = reply.indexOf('\n');
                                int code = Integer.parseInt(reply.substring(0, separator));
                                if (code < ShizukuTimelineService.COMPLETED || code > ShizukuTimelineService.RESTORE_FAILED) {
                                    throw new IllegalArgumentException("Invalid status");
                                }
                                result = code;
                                log = reply.substring(separator + 1).trim();
                                if (!assistantOnly && (!snapshot.equals(service.readDisplayDensity())
                                        || !prefs.edit().remove(DENSITY_SNAPSHOT).commit())) {
                                    result = ShizukuTimelineService.RESTORE_FAILED;
                                    log = appContext.getString(R.string.timeline_recovery_restore_failed) + "\n" + log;
                                }
                            }
                        }
                    } catch (Throwable error) {
                        result = assistantOnly ? ShizukuTimelineService.FAILED : ShizukuTimelineService.RESTORE_FAILED;
                        log = appContext.getString(R.string.timeline_recovery_binding_failed,
                                error.getClass().getSimpleName());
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
            if (!started) finish(this, UNAVAILABLE, appContext.getString(R.string.timeline_recovery_shizuku));
            // An ongoing command may still be restoring density. Let its binder call finish.
        }
    }
}
