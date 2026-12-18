package com.rsps1008.fcmguard;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

/** Executes one user-requested repair through the visible application settings pages. */
public final class TimelineAccessibilityService extends AccessibilityService {
    static volatile TimelineAccessibilityService instance;
    private static final String[] PACKAGES = {"com.google.android.apps.maps", "com.google.android.gms"};
    private static final long MAPS_START_TIMEOUT_MS = 5000;
    private static final long MAPS_FOREGROUND_MS = 20000;
    private static final String[] STOP = {"強制停止", "強行停止", "强制停止", "强行停止", "Force stop", "結束運行", "结束运行", "結束執行", "结束执行", "停止運行", "停止运行", "Forcer l’arrêt", "Forcer l\'arrêt", "강제 종료", "Forzar detención", "Forzar cierre", "Forçar paragem", "Forçar parada", "Stopp erzwingen", "Остановить", "Принудительно остановить"};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int step = -1;
    private boolean notificationRequest;
    private boolean confirming;
    private long confirmedAt;
    private long deadline;
    private long disabledSince;
    private long lastClick;
    private String label;
    private Runnable restoreAfterLaunch;

    static boolean isRepairRunning() {
        return instance != null && instance.step >= 0;
    }

    @Override protected void onServiceConnected() {
        instance = this;
        if (!TimelineDisplayDensity.restore(this)) {
            TimelineDisplayDensity.notifyRestoreRequired(this);
            Toast.makeText(this, R.string.timeline_recovery_restore_failed, Toast.LENGTH_LONG).show();
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { abort(); }
    @Override public void onDestroy() { abort(); instance = null; super.onDestroy(); }

    boolean startRepair(boolean fromNotification) {
        // Duplicate Activity launches can race after the service has already begun
        // this user-requested repair. Treat them as handled instead of reporting failure.
        if (step >= 0) return true;
        if (TimelineRecovery.isBusy() || TimelineRecovery.hasPendingDensity(this)) return false;
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (keyguard == null || keyguard.isKeyguardLocked() || power == null || !power.isInteractive()) return false;
        if (!TimelineDisplayDensity.restore(this) || !TimelineDisplayDensity.begin(this)) {
            TimelineDisplayDensity.notifyRestoreRequired(this);
            return false;
        }
        notificationRequest = fromNotification;
        step = 0;
        try { openTarget(); return true; } catch (Throwable error) { abort(); return false; }
    }

    private void openTarget() throws Exception {
        ApplicationInfo info = getPackageManager().getApplicationInfo(PACKAGES[step], 0);
        label = getPackageManager().getApplicationLabel(info).toString();
        confirming = false;
        confirmedAt = 0;
        disabledSince = 0;
        deadline = android.os.SystemClock.elapsedRealtime() + 35000;
        Intent intent = new Intent("miui.intent.action.APP_MANAGER_APPLICATION_DETAIL")
                .setPackage("com.miui.securitycenter")
                .putExtra("package_name", PACKAGES[step])
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(intent);
        } catch (Throwable ignored) {
            Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + PACKAGES[step]))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(fallback);
        }
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (step < 0) return;
            try {
                if (!screenAvailable()) { abort(); return; }
                if (android.os.SystemClock.elapsedRealtime() > deadline) { abort(); return; }
                if (confirmedAt != 0 && android.os.SystemClock.elapsedRealtime() - confirmedAt >= 1800) { next(); return; }
                int flags = getPackageManager().getApplicationInfo(PACKAGES[step], 0).flags;
                if ((flags & ApplicationInfo.FLAG_STOPPED) != 0) { next(); return; }
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null) {
                    String pkg = String.valueOf(root.getPackageName());
                    if (pkg.equals("com.android.settings") || pkg.equals("com.miui.securitycenter")) {
                        if (confirming) {
                            AccessibilityNodeInfo ok = findId(root, "android:id/button1");
                            if (ok != null && ok.isEnabled() && click(ok)) confirmedAt = android.os.SystemClock.elapsedRealtime();
                        } else if (findLabel(root, label)) {
                            AccessibilityNodeInfo stop = findAction(root, STOP);
                            AccessibilityNodeInfo action = clickableContainer(stop);
                            if (action != null && !action.isEnabled()) {
                                if (disabledSince == 0) disabledSince = android.os.SystemClock.elapsedRealtime();
                                else if (android.os.SystemClock.elapsedRealtime() - disabledSince >= 6000) { next(); return; }
                            } else {
                                disabledSince = 0;
                                if (action != null && click(action)) confirming = true;
                            }
                        }
                    }
                }
                handler.postDelayed(this, 700);
            } catch (Throwable error) { abort(); }
        }
    };

    private boolean click(AccessibilityNodeInfo node) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastClick < 1500) return false;
        for (AccessibilityNodeInfo n = node; n != null; n = n.getParent()) {
            if (n.isClickable() && n.isEnabled() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastClick = now;
                return true;
            }
        }
        return false;
    }
    private boolean screenAvailable() {
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        return keyguard != null && !keyguard.isKeyguardLocked() && power != null && power.isInteractive();
    }
    private boolean findLabel(AccessibilityNodeInfo root, String expected) {
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(expected)) {
            if (node.isVisibleToUser() && !node.isEditable() && node.getText() != null
                    && expected.contentEquals(node.getText().toString().trim())) return true;
        }
        return false;
    }
    private AccessibilityNodeInfo findAction(AccessibilityNodeInfo root, String[] words) {
        for (String word : words) {
            java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(word);
            for (AccessibilityNodeInfo node : nodes) {
                if (node.isVisibleToUser() && node.getText() != null
                        && word.contentEquals(node.getText().toString().trim())
                        && clickableContainer(node) != null) return node;
            }
        }
        return null;
    }
    private AccessibilityNodeInfo clickableContainer(AccessibilityNodeInfo node) {
        for (int depth = 0; node != null && depth < 5; depth++, node = node.getParent()) {
            if (node.isClickable()) return node;
        }
        return null;
    }
    private AccessibilityNodeInfo findId(AccessibilityNodeInfo root, String id) {
        java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
        return nodes.isEmpty() ? null : nodes.get(0);
    }
    private void next() throws Exception {
        if (++step < PACKAGES.length) { openTarget(); return; }
        Intent maps = getPackageManager().getLaunchIntentForPackage(PACKAGES[0]);
        if (maps == null) { abort(); return; }
        startActivity(maps.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        long launchedAt = android.os.SystemClock.elapsedRealtime();
        restoreAfterLaunch = new Runnable() {
            private long mapsSeenAt = -1;
            @Override public void run() {
                if (step < 0) { restoreAfterLaunch = null; return; }
                try {
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (!screenAvailable()) { restoreAfterLaunch = null; abort(); return; }
                    AccessibilityNodeInfo root = getRootInActiveWindow();
                    boolean mapsForeground = root != null
                            && PACKAGES[0].contentEquals(String.valueOf(root.getPackageName()));
                    if (mapsForeground && mapsSeenAt < 0) mapsSeenAt = now;
                    if ((mapsSeenAt < 0 && now - launchedAt >= MAPS_START_TIMEOUT_MS)
                            || (mapsSeenAt >= 0 && !mapsForeground)) {
                        restoreAfterLaunch = null;
                        abort();
                        return;
                    }
                    if (mapsSeenAt < 0 || now - mapsSeenAt < MAPS_FOREGROUND_MS) {
                        handler.postDelayed(this, 700);
                        return;
                    }
                    restoreAfterLaunch = null;
                    boolean restored = TimelineDisplayDensity.restore(TimelineAccessibilityService.this);
                    step = -1;
                    if (!restored) {
                        TimelineDisplayDensity.notifyRestoreRequired(TimelineAccessibilityService.this);
                        Toast.makeText(TimelineAccessibilityService.this, R.string.timeline_recovery_restore_failed, Toast.LENGTH_LONG).show();
                        disableAccessibilityAfterUse();
                        return;
                    }
                    TimelineRestartMonitor.accessibilityCompleted(TimelineAccessibilityService.this, notificationRequest);
                    disableAccessibilityAfterUse();
                } catch (Throwable error) {
                    restoreAfterLaunch = null;
                    abort();
                }
            }
        };
        handler.post(restoreAfterLaunch);
    }
    private void abort() {
        if (step < 0) return;
        step = -1;
        handler.removeCallbacks(tick);
        if (restoreAfterLaunch != null) {
            handler.removeCallbacks(restoreAfterLaunch);
            restoreAfterLaunch = null;
        }
        TimelineRecovery.preferences(this).edit().putLong(TimelineRecovery.LAST_FINISHED_AT, System.currentTimeMillis()).apply();
        boolean restored = TimelineDisplayDensity.restore(this);
        if (!restored) TimelineDisplayDensity.notifyRestoreRequired(this);
        Toast.makeText(this, restored ? R.string.timeline_recovery_failed : R.string.timeline_recovery_restore_failed, Toast.LENGTH_LONG).show();
        disableAccessibilityAfterUse();
    }

    private void disableAccessibilityAfterUse() {
        if (TimelineRecovery.shouldDisableAccessibilityAfterUse(this)) disableSelf();
    }
}
