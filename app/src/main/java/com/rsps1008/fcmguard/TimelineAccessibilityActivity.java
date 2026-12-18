package com.rsps1008.fcmguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public final class TimelineAccessibilityActivity extends Activity {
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
        new AlertDialog.Builder(this).setMessage(R.string.timeline_accessibility_enable)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Throwable ignored) { }
                    finish();
                }).setNegativeButton(android.R.string.cancel, (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
    }
}
