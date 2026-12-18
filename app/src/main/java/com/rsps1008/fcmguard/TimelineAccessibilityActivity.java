package com.rsps1008.fcmguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ComponentName;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.Toast;

import java.util.LinkedHashSet;
import java.util.Set;

public final class TimelineAccessibilityActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long enableDeadline;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.timeline_accessibility_secure_required, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        TimelineAccessibilityService service = TimelineAccessibilityService.instance;
        if (service != null) {
            if (!service.startRepair(TimelineRestartMonitor.ACTION_REPAIR.equals(getIntent().getAction()))) Toast.makeText(this, R.string.timeline_accessibility_start_failed, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (enableServiceWithSecureSettings()) {
            enableDeadline = android.os.SystemClock.elapsedRealtime() + 10000;
            handler.post(waitForService);
            return;
        }
        new AlertDialog.Builder(this).setMessage(R.string.timeline_accessibility_enable)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Throwable ignored) { }
                    finish();
                }).setNegativeButton(android.R.string.cancel, (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
    }

    private boolean enableServiceWithSecureSettings() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        try {
            String component = new ComponentName(this, TimelineAccessibilityService.class).flattenToString();
            String current = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            Set<String> enabled = new LinkedHashSet<>();
            if (!TextUtils.isEmpty(current)) {
                TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
                splitter.setString(current);
                for (String item : splitter) if (!TextUtils.isEmpty(item.trim())) enabled.add(item.trim());
            }
            enabled.add(component);
            String updated = TextUtils.join(":", enabled);
            if (!Settings.Secure.putString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)) return false;
            if (!Settings.Secure.putInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1)) return false;
            String verified = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return containsComponent(verified, component)
                    && Settings.Secure.getInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1;
        } catch (Throwable error) { return false; }
    }

    private static boolean containsComponent(String value, String component) {
        if (TextUtils.isEmpty(value)) return false;
        TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
        splitter.setString(value);
        for (String item : splitter) if (component.equals(item.trim())) return true;
        return false;
    }

    private final Runnable waitForService = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            TimelineAccessibilityService service = TimelineAccessibilityService.instance;
            if (service != null) {
                if (!service.startRepair(TimelineRestartMonitor.ACTION_REPAIR.equals(getIntent().getAction()))) {
                    Toast.makeText(TimelineAccessibilityActivity.this,
                            R.string.timeline_accessibility_start_failed, Toast.LENGTH_LONG).show();
                }
                finish();
            } else if (android.os.SystemClock.elapsedRealtime() >= enableDeadline) {
                Toast.makeText(TimelineAccessibilityActivity.this,
                        R.string.timeline_accessibility_start_failed, Toast.LENGTH_LONG).show();
                finish();
            } else {
                handler.postDelayed(this, 200);
            }
        }
    };

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
