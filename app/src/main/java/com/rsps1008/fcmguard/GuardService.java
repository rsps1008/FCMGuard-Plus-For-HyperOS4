package com.rsps1008.fcmguard;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

public class GuardService extends Service {
    // v2 intentionally uses a new channel id. Android does not allow an app to raise
    // an existing channel from IMPORTANCE_MIN to IMPORTANCE_LOW after creation.
    private static final String CHANNEL_ID = "fcm_guard_persistent_v2";
    private static final int NOTIFICATION_ID = 426;
    private static final long FALLBACK_INTERVAL_MS = 30L * 60L * 1000L;
    private static final long LIST_SYNC_COOLDOWN_MS = 5L * 60L * 1000L;
    private static final String EXTRA_FOREGROUND_START = "foreground_start";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ContentObserver observer;
    private String observedKey;
    private String observedRequiredItem;
    private boolean observedLocationHistory;
    private Boolean observedProtectionEnabled;
    private Boolean appliedPersistentMode;
    private boolean fallbackScheduled;
    private boolean foreground;
    private ContentObserver nightObserver;
    private NightFcmProtection night;
    private volatile boolean aurogonInFlight;
    private volatile boolean alarmAllowListInFlight;
    private HandlerThread repairThread;
    private Handler repairHandler;
    private volatile boolean destroyed;
    private long lastListSyncAt = -1;
    private boolean lastAurogonReady;
    private boolean lastAlarmReady;
    private final Runnable nightRepair = () -> night.maintain();
    private final Runnable nightChanged = () -> {
        if (!destroyed) reconcileNightObserver();
    };

    private final Runnable fallbackCheck = new Runnable() {
        @Override public void run() {
            repair(false);
            maintainListsIfDue();
            TimelineRestartMonitor.check(GuardService.this);
            handler.postDelayed(this, FALLBACK_INTERVAL_MS);
        }
    };

    private final Runnable repairDebounced = new Runnable() {
        @Override public void run() {
            repair(true);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        repairThread = new HandlerThread("MilletGuard");
        repairThread.start();
        repairHandler = new Handler(repairThread.getLooper());
        night = NightFcmProtection.get(this);
        night.listen(nightChanged);
        night.whenReady(() -> handler.post(() -> {
            if (destroyed) return;
            reconcileNightObserver();
            night.maintain();
        }));
    }

    static boolean hasEnabledProtection(Context context) {
        return SettingsGuard.isProtectionEnabled(context) || TimelineRestartMonitor.isEnabled(context) || NightFcmProtection.get(context).isEnabled()
                || (AurogonProtection.isAutoSyncEnabled(context)
                    && AurogonProtection.hasSecureSettingsPermission(context))
                || (AlarmAllowListProtection.isAutoSyncEnabled(context) && Settings.System.canWrite(context));
    }

    static void start(Context context) {
        Intent intent = new Intent(context, GuardService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && SettingsGuard.usePersistentNotification(context)) {
            intent.putExtra(EXTRA_FOREGROUND_START, true);
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    /** Boot may arrive while Android disallows starting a background service. */
    static void startFromBoot(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { start(context); return; }
        Intent intent = new Intent(context, GuardService.class).putExtra(EXTRA_FOREGROUND_START, true);
        context.startForegroundService(intent);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        boolean foregroundRequested = intent != null && intent.getBooleanExtra(EXTRA_FOREGROUND_START, false);
        applyExecutionMode(foregroundRequested);
        if (night.isInitialized() && !hasEnabledProtection(this)) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        boolean configChanged = registerObserverIfNeeded();
        if (configChanged || !fallbackScheduled) {
            handler.removeCallbacks(fallbackCheck);
            handler.post(fallbackCheck);
            fallbackScheduled = true;
        } else {
            maintainListsIfDue();
        }
        return START_STICKY;
    }

    private void repair(boolean notifyFailure) {
        if (destroyed) return;
        night.maintain();
        repairHandler.post(() -> {
            if (destroyed) return;
            if (!SettingsGuard.isProtectionEnabled(this)) return;
            try {
                SettingsGuard.Result result = SettingsGuard.repair(this);
                if (result.changed) FcmReconnect.kick(this);
                handler.post(() -> {
                    if (destroyed) return;
                    if (result.changed) refreshNotification(getString(R.string.notification_repaired));
                    else if (!result.success && notifyFailure) refreshNotification(result.message);
                });
            } catch (Throwable error) { night.serviceFailure(error); }
        });
    }

    private void maintainListsIfDue() {
        long now = android.os.SystemClock.elapsedRealtime();
        boolean aurogonReady = AurogonProtection.isAutoSyncEnabled(this)
                && AurogonProtection.hasSecureSettingsPermission(this);
        boolean alarmReady = AlarmAllowListProtection.isAutoSyncEnabled(this) && Settings.System.canWrite(this);
        boolean newlyReady = (aurogonReady && !lastAurogonReady) || (alarmReady && !lastAlarmReady);
        lastAurogonReady = aurogonReady;
        lastAlarmReady = alarmReady;
        if (!newlyReady && lastListSyncAt >= 0 && now - lastListSyncAt < LIST_SYNC_COOLDOWN_MS) return;
        lastListSyncAt = now;
        maintainAurogon();
        maintainAlarmAllowList();
    }

    private void maintainAurogon() {
        if (!AurogonProtection.isAutoSyncEnabled(this)) return;
        if (!AurogonProtection.hasSecureSettingsPermission(this)) {
            AurogonProtection.failure(this, "WRITE_SECURE_SETTINGS not granted; request through Shizuku");
            return;
        }
        if (aurogonInFlight || repairHandler == null) return;
        aurogonInFlight = true;
        repairHandler.post(() -> {
            try {
                if (!destroyed) AurogonProtection.syncCurrentAutostartApps(this);
            } finally {
                aurogonInFlight = false;
            }
        });
    }

    private void maintainAlarmAllowList() {
        if (!AlarmAllowListProtection.isAutoSyncEnabled(this)) return;
        if (!Settings.System.canWrite(this)) {
            AlarmAllowListProtection.failure(this, "WRITE_SETTINGS permission not granted");
            return;
        }
        if (alarmAllowListInFlight || repairHandler == null) return;
        alarmAllowListInFlight = true;
        repairHandler.post(() -> {
            try {
                if (!destroyed) AlarmAllowListProtection.syncCurrentAutostartApps(this);
            } finally {
                alarmAllowListInFlight = false;
            }
        });
    }
    private boolean registerObserverIfNeeded() {
        String key = SettingsGuard.getConfiguredKey(this);
        String requiredItem = SettingsGuard.getConfiguredRequiredItem(this);
        boolean locationHistory = SettingsGuard.isLocationHistoryWhitelistEnabled(this);
        boolean protectionEnabled = SettingsGuard.isProtectionEnabled(this);
        boolean keyChanged = !key.equals(observedKey);
        boolean changed = keyChanged || !requiredItem.equals(observedRequiredItem)
                || locationHistory != observedLocationHistory
                || observedProtectionEnabled == null || observedProtectionEnabled != protectionEnabled;
        observedRequiredItem = requiredItem;
        observedLocationHistory = locationHistory;
        observedProtectionEnabled = protectionEnabled;

        if (!keyChanged && protectionEnabled && observer != null) return changed;
        if (!keyChanged && !protectionEnabled && observer == null) return changed;

        ContentResolver resolver = getContentResolver();
        try {
            if (observer != null) resolver.unregisterContentObserver(observer);
        } catch (Throwable ignored) {}

        observer = null;
        observedKey = key;
        if (!protectionEnabled) return changed;
        observer = new ContentObserver(handler) {
            @Override public void onChange(boolean selfChange, Uri uri) {
                handler.removeCallbacks(repairDebounced);
                handler.postDelayed(repairDebounced, 400L);
            }
        };
        resolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer
        );
        return true;
    }

    private void reconcileNightObserver() {
        if (night.isEnabled() && nightObserver == null) {
            ContentObserver candidate = new ContentObserver(handler) {
                @Override public void onChange(boolean selfChange, Uri uri) {
                    handler.removeCallbacks(nightRepair);
                    handler.postDelayed(nightRepair, 400L);
                }
            };
            try {
                getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(NightProtectionEngine.KEY), false, candidate);
                nightObserver = candidate;
                night.observer(true);
            } catch (Throwable e) { night.serviceFailure(e); }
        } else if (!night.isEnabled() && nightObserver != null) {
            try { getContentResolver().unregisterContentObserver(nightObserver); }
            catch (Throwable e) { night.serviceFailure(e); }
            nightObserver = null;
            handler.removeCallbacks(nightRepair);
            night.observer(false);
        }
        if (fallbackScheduled && night.isInitialized() && !hasEnabledProtection(this)) stopSelf();
    }

    private void applyExecutionMode(boolean foregroundRequested) {
        boolean persistent = SettingsGuard.usePersistentNotification(this);
        boolean modeChanged = appliedPersistentMode == null || appliedPersistentMode != persistent;
        appliedPersistentMode = persistent;
        if (persistent || foregroundRequested) {
            if (modeChanged || !foreground) ensureNotificationChannel(this);
            // A foreground-service start must always be answered, and reposting also
            // restores the notification if the user re-enabled notifications in Settings.
            startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.notification_active)));
            foreground = true;
        }
        if (!persistent && (modeChanged || foreground)) {
            if (foreground) stopForeground(true);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFICATION_ID);
            foreground = false;
        }
    }

    /**
     * Creates the visible-but-silent foreground-service channel. Returns true only
     * when this call created the channel for the first time.
     */
    public static boolean ensureNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;

        boolean created = nm.getNotificationChannel(CHANNEL_ID) == null;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription(context.getString(R.string.notification_channel_description));
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.enableLights(false);
        channel.setSound(null, null);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        nm.createNotificationChannel(channel);
        return created;
    }

    /** True when Android will actually place the foreground notification in the shade. */
    public static boolean canShowPersistentNotification(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !nm.areNotificationsEnabled()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = nm.getNotificationChannel(CHANNEL_ID);
            return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
        }
        return true;
    }

    @Override public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        fallbackScheduled = false;
        if (night != null) {
            night.unlisten(nightChanged);
            night.observer(false);
        }
        if (repairHandler != null) repairHandler.removeCallbacksAndMessages(null);
        if (repairThread != null) repairThread.quitSafely();
        try { if (nightObserver != null) getContentResolver().unregisterContentObserver(nightObserver); }
        catch (Throwable ignored) {}
        try {
            if (observer != null) getContentResolver().unregisterContentObserver(observer);
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void refreshNotification(String text) {
        if (!foreground) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }

        return builder
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(pi)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }
}
