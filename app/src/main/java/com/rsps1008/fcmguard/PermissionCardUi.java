package com.rsps1008.fcmguard;

import android.content.pm.PackageManager;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** Displays actual app permissions and grants privileged permissions only on a button press. */
final class PermissionCardUi {
    private static final int SECURE_REQUEST = 42608;
    private static final int DUMP_REQUEST = 42609;
    private static final String SECURE = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String DUMP = "android.permission.DUMP";
    private final MainActivity activity;
    private boolean granting;

    PermissionCardUi(MainActivity activity) {
        this.activity = activity;
        activity.findViewById(R.id.permission_system_button).setOnClickListener(v -> activity.openWriteSettings());
        View secureButton = activity.findViewById(R.id.permission_secure_button);
        View dumpButton = activity.findViewById(R.id.permission_dump_button);
        secureButton.setContentDescription(activity.getString(R.string.permission_grant_shizuku) + " WRITE_SECURE_SETTINGS");
        dumpButton.setContentDescription(activity.getString(R.string.permission_grant_shizuku) + " DUMP");
        secureButton.setOnClickListener(v -> request(SECURE_REQUEST));
        dumpButton.setOnClickListener(v -> request(DUMP_REQUEST));
        render();
    }

    static boolean handles(int code) { return code == SECURE_REQUEST || code == DUMP_REQUEST; }

    void render() {
        boolean system = false;
        try { system = Settings.System.canWrite(activity); } catch (Throwable ignored) {}
        renderRow(R.id.permission_system_status, R.id.permission_system_button, system);
        renderRow(R.id.permission_secure_status, R.id.permission_secure_button, has(SECURE));
        renderRow(R.id.permission_dump_status, R.id.permission_dump_button, has(DUMP));
    }

    private boolean has(String permission) {
        return activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void renderRow(int statusId, int buttonId, boolean granted) {
        TextView status = activity.findViewById(statusId);
        status.setText(granted ? R.string.permission_state_granted : R.string.permission_state_missing);
        status.setTextColor(activity.getColor(granted ? R.color.badge_text_green : R.color.text_secondary));
        View button = activity.findViewById(buttonId);
        button.setVisibility(granted ? View.GONE : View.VISIBLE);
        button.setEnabled(!granting);
    }

    private void request(int code) {
        if (granting) return;
        ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(code);
        if (state == ShizukuAutostartManager.RequestState.GRANTED) grant(code);
        else if (state != ShizukuAutostartManager.RequestState.REQUESTED) {
            int message = state == ShizukuAutostartManager.RequestState.DENIED
                    ? R.string.shizuku_access_denied
                    : state == ShizukuAutostartManager.RequestState.UNSUPPORTED
                    ? R.string.shizuku_not_supported : R.string.shizuku_not_running;
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    void onPermissionResult(int code, int result) {
        if (result == PackageManager.PERMISSION_GRANTED && ShizukuAutostartManager.hasPermission()) grant(code);
        else Toast.makeText(activity, R.string.shizuku_access_denied, Toast.LENGTH_LONG).show();
    }

    private void grant(int code) {
        String permission = code == SECURE_REQUEST ? SECURE : DUMP;
        if (has(permission)) { render(); return; }
        if (ShizukuAutostartManager.isAdbPermissionLimited()) {
            Toast.makeText(activity, R.string.adb_permission_limited_toast, Toast.LENGTH_LONG).show();
            return;
        }
        granting = true;
        render();
        ShizukuAutostartManager.Callback callback = (success, detail) -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            granting = false;
            render();
            if (!success || !has(permission)) {
                activity.showOperationError(activity.getString(R.string.timeline_permission_failed,
                        code == SECURE_REQUEST ? "WRITE_SECURE_SETTINGS" : "DUMP", detail));
            }
        };
        if (code == SECURE_REQUEST) activity.shizukuManager().grantSecureSettings(activity.getPackageName(), callback);
        else activity.shizukuManager().grantDump(activity.getPackageName(), callback);
    }
}
