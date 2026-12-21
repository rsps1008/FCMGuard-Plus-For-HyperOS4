package com.rsps1008.fcmguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.List;
import java.util.Date;

final class TimelineRecoveryUi {
    static final int REQUEST_CODE = 42602;
    static final int MANUAL_REQUEST_CODE = 42603;
    static final int ASSISTANT_REPAIR_REQUEST_CODE = 42604;
    static final int RESTART_REQUEST_CODE = 42605;
    static final int ACCESSIBILITY_REQUEST_CODE = 42606;
    static final int DENSITY_REQUEST_CODE = 42607;
    private static final int ENABLE_SCHEDULE = 0;
    private static final int ENABLE_MONITOR = 1;
    private static final int START_ACCESSIBILITY = 2;

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Switch toggle;
    private final Switch restartToggle;
    private final Button time;
    private final Switch assistantSwitch;
    private final Switch accessibilityDisableAfterUse;
    private final Button assistantPicker;
    private final TextView status;
    private final TextView lastRun;
    private final Button runNow;
    private final Button assistantRepairNow;
    private final Button log;
    private final TextView restartProcessStart;
    private final TextView restartLastRun;
    private boolean rendering;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> render();

    TimelineRecoveryUi(Activity activity) {
        this.activity = activity;
        prefs = TimelineRecovery.preferences(activity);
        toggle = activity.findViewById(R.id.timelineRecoverySwitch);
        restartToggle = activity.findViewById(R.id.timelineRestartSwitch);
        time = activity.findViewById(R.id.timelineRecoveryTime);
        assistantSwitch = activity.findViewById(R.id.timelineAssistantSwitch);
        accessibilityDisableAfterUse = activity.findViewById(R.id.timelineAccessibilityDisableAfterUse);
        accessibilityDisableAfterUse.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) TimelineRecovery.setDisableAccessibilityAfterUse(activity, checked);
        });
        assistantPicker = activity.findViewById(R.id.timelineAssistantPicker);
        status = activity.findViewById(R.id.timelineRecoveryStatus);
        lastRun = activity.findViewById(R.id.timelineRecoveryLastRun);
        runNow = activity.findViewById(R.id.timelineRecoveryRunNow);
        assistantRepairNow = activity.findViewById(R.id.timelineRepairAssistantRunNow);
        log = activity.findViewById(R.id.timelineRecoveryLog);
        restartProcessStart = activity.findViewById(R.id.timelineRestartProcessStart);
        restartLastRun = activity.findViewById(R.id.timelineRestartLastRun);
        activity.findViewById(R.id.timelineRestoreDensity).setOnClickListener(view -> {
            if (TimelineRecovery.hasPendingDensity(activity)) {
                requestDensityRestore();
                return;
            }
            if (!TimelineDisplayDensity.restore(activity)) {
                TimelineDisplayDensity.notifyRestoreRequired(activity);
                Toast.makeText(activity, R.string.timeline_recovery_restore_failed, Toast.LENGTH_LONG).show();
            }
            render();
        });
        runNow.setOnClickListener(view -> requestManualRun());
        activity.findViewById(R.id.timelineAccessibilityRunNow).setOnClickListener(view -> requestAccessibilityRun());
        assistantRepairNow.setOnClickListener(view -> requestAssistantRepair());
        log.setOnClickListener(view -> showLog());
        restartToggle.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            if (!checked) {
                TimelineRestartMonitor.setEnabled(activity, false);
                try { GuardService.start(activity); } catch (Throwable ignored) { }
                render();
                return;
            }
            if (hasPermission("android.permission.DUMP") && hasPermission("android.permission.WRITE_SECURE_SETTINGS")) {
                enableRestartMonitor();
                return;
            }
            ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(RESTART_REQUEST_CODE);
            if (state == ShizukuAutostartManager.RequestState.GRANTED) enableRestartMonitor();
            else {
                render();
                if (state != ShizukuAutostartManager.RequestState.REQUESTED)
                    Toast.makeText(activity, R.string.timeline_recovery_shizuku, Toast.LENGTH_LONG).show();
            }
        });
        assistantSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            TimelineRecovery.setAssistantSwitchEnabled(activity, checked);
            render();
        });
        assistantPicker.setOnClickListener(view -> showAssistantPicker());
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            if (!checked) {
                setEnabled(false);
                return;
            }
            ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(REQUEST_CODE);
            if (state == ShizukuAutostartManager.RequestState.GRANTED) {
                preparePermissions(ENABLE_SCHEDULE);
            } else {
                render();
                if (state != ShizukuAutostartManager.RequestState.REQUESTED) {
                    Toast.makeText(activity, R.string.timeline_recovery_shizuku, Toast.LENGTH_LONG).show();
                }
            }
        });
        time.setOnClickListener(view -> {
            int minutes = TimelineRecovery.minuteOfDay(activity);
            new TimePickerDialog(activity, (picker, hour, minute) -> {
                TimelineRecovery.setTime(activity, hour, minute);
                render();
            }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(activity)).show();
        });
        render();
    }

    void onPermissionResult(int requestCode, int result) {
        boolean manual = requestCode == MANUAL_REQUEST_CODE;
        boolean assistantRepair = requestCode == ASSISTANT_REPAIR_REQUEST_CODE;
        if (result == PackageManager.PERMISSION_GRANTED && ShizukuAutostartManager.hasPermission()) {
            if (requestCode == DENSITY_REQUEST_CODE) runDensityRestore();
            else if (requestCode == RESTART_REQUEST_CODE) enableRestartMonitor();
            else if (manual) TimelineRecovery.runManual(activity);
            else if (assistantRepair) runAssistantRepair();
            else if (requestCode == ACCESSIBILITY_REQUEST_CODE) preparePermissions(START_ACCESSIBILITY);
            else preparePermissions(ENABLE_SCHEDULE);
        } else {
            if (manual) TimelineRecovery.recordManualPermissionFailure(activity);
            int message = requestCode == ACCESSIBILITY_REQUEST_CODE
                    ? R.string.shizuku_access_denied
                    : assistantRepair ? R.string.timeline_assistant_repair_shizuku
                    : R.string.timeline_recovery_shizuku;
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    void requestDensityRestore() {
        ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(DENSITY_REQUEST_CODE);
        if (state == ShizukuAutostartManager.RequestState.GRANTED) runDensityRestore();
        else if (state != ShizukuAutostartManager.RequestState.REQUESTED)
            Toast.makeText(activity, R.string.timeline_recovery_shizuku, Toast.LENGTH_LONG).show();
    }

    private void runDensityRestore() {
        TimelineRecovery.restoreDensity(activity, result -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            int message = result == ShizukuTimelineService.COMPLETED ? R.string.timeline_density_restored
                    : result == TimelineRecovery.BUSY ? R.string.timeline_recovery_busy
                    : R.string.timeline_recovery_restore_failed;
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            render();
        });
        render();
    }

    private void requestAssistantRepair() {
        if (TimelineRecovery.isRunning()) return;
        ShizukuAutostartManager.RequestState state =
                ShizukuAutostartManager.requestPermission(ASSISTANT_REPAIR_REQUEST_CODE);
        if (state == ShizukuAutostartManager.RequestState.GRANTED) {
            runAssistantRepair();
        } else if (state != ShizukuAutostartManager.RequestState.REQUESTED) {
            Toast.makeText(activity, R.string.timeline_assistant_repair_shizuku, Toast.LENGTH_LONG).show();
        }
    }

    private void runAssistantRepair() {
        String packageName = TimelineRecovery.assistantPackage(activity);
        String label = TimelineRecovery.resolveAssistantDisplayLabel(activity, packageName);
        assistantRepairNow.setEnabled(false);
        TimelineRecovery.runAssistantRepair(activity, result -> {
            assistantRepairNow.setEnabled(true);
            render();
            Toast.makeText(activity, result == ShizukuTimelineService.COMPLETED
                    ? activity.getString(R.string.timeline_assistant_repair_done, label)
                    : activity.getString(R.string.timeline_assistant_repair_failed), Toast.LENGTH_LONG).show();
        });
        render();
    }

    void requestManualRun() {
        if (TimelineRecovery.isRunning()) return;
        ShizukuAutostartManager.RequestState state =
                ShizukuAutostartManager.requestPermission(MANUAL_REQUEST_CODE);
        if (state == ShizukuAutostartManager.RequestState.GRANTED) {
            TimelineRecovery.runManual(activity);
        } else if (state != ShizukuAutostartManager.RequestState.REQUESTED) {
            TimelineRecovery.recordManualPermissionFailure(activity);
            Toast.makeText(activity, R.string.timeline_recovery_shizuku, Toast.LENGTH_LONG).show();
        }
    }

    private void showAssistantPicker() {
        List<TimelineRecovery.AssistantOption> options = TimelineRecovery.findInstalledAssistants(activity);
        if (options.isEmpty()) {
            Toast.makeText(activity, R.string.timeline_assistant_none_installed, Toast.LENGTH_LONG).show();
            return;
        }
        String current = TimelineRecovery.assistantPackage(activity);
        CharSequence[] items = new CharSequence[options.size()];
        int checked = -1;
        for (int i = 0; i < options.size(); i++) {
            TimelineRecovery.AssistantOption opt = options.get(i);
            items[i] = opt.label + " (" + opt.packageName + ")";
            if (opt.packageName.equals(current)) checked = i;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.timeline_assistant_picker_title)
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    if (which >= 0 && which < options.size()) {
                        TimelineRecovery.setAssistantPackage(activity, options.get(which).packageName);
                        render();
                    }
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showLog() {
        String details = prefs.getString(TimelineRecovery.LAST_LOG, "");
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.timeline_recovery_log)
                .setMessage(details == null || details.isEmpty()
                        ? activity.getString(R.string.timeline_recovery_no_log) : details)
                .setPositiveButton(android.R.string.ok, null)
                .show();
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
    }

    private void setEnabled(boolean enabled) {
        TimelineRecovery.setEnabled(activity, enabled);
        render();
    }

    private boolean hasPermission(String permission) {
        return activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void enableRestartMonitor() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            Toast.makeText(activity, R.string.timeline_monitor_android_required, Toast.LENGTH_LONG).show();
            render();
            return;
        }
        preparePermissions(ENABLE_MONITOR);
    }

    private void requestAccessibilityRun() {
        if (hasPermission("android.permission.WRITE_SECURE_SETTINGS")
                && (hasPermission("android.permission.DUMP") || !ShizukuAutostartManager.hasPermission())) {
            permissionsReady(START_ACCESSIBILITY);
            return;
        }
        ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(ACCESSIBILITY_REQUEST_CODE);
        if (state == ShizukuAutostartManager.RequestState.GRANTED) preparePermissions(START_ACCESSIBILITY);
        else if (state != ShizukuAutostartManager.RequestState.REQUESTED) {
            int message;
            if (state == ShizukuAutostartManager.RequestState.NOT_RUNNING) {
                message = R.string.timeline_recovery_shizuku;
            } else if (state == ShizukuAutostartManager.RequestState.DENIED) {
                message = R.string.shizuku_access_denied;
            } else if (state == ShizukuAutostartManager.RequestState.UNSUPPORTED) {
                message = R.string.shizuku_not_supported;
            } else {
                message = R.string.timeline_accessibility_secure_required;
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    private void permissionsReady(int action) {
        ((MainActivity) activity).refreshPermissionCard();
        if (action == ENABLE_MONITOR) finishEnableRestartMonitor();
        else if (action == ENABLE_SCHEDULE) setEnabled(true);
        else try {
            activity.startActivity(new android.content.Intent(activity, TimelineAccessibilityActivity.class));
        } catch (Throwable error) {
            Toast.makeText(activity, R.string.timeline_accessibility_start_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void preparePermissions(int action) {
        boolean dumpNeeded = !hasPermission("android.permission.DUMP");
        boolean secureNeeded = !hasPermission("android.permission.WRITE_SECURE_SETTINGS");
        if (!dumpNeeded && !secureNeeded) {
            permissionsReady(action);
            return;
        }
        ShizukuAutostartManager manager = ((MainActivity) activity).shizukuManager();
        Runnable grantSecure = () -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (hasPermission("android.permission.WRITE_SECURE_SETTINGS")) {
                permissionsReady(action);
                return;
            }
            manager.grantSecureSettings(activity.getPackageName(), (success, detail) -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (success && hasPermission("android.permission.WRITE_SECURE_SETTINGS")) {
                    permissionsReady(action);
                } else {
                    ((MainActivity) activity).showOperationError(activity.getString(R.string.timeline_permission_failed, "WRITE_SECURE_SETTINGS", detail));
                    render();
                }
            });
        };
        if (!dumpNeeded) { grantSecure.run(); return; }
        manager.grantDump(activity.getPackageName(), (success, detail) -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            ((MainActivity) activity).refreshPermissionCard();
            if (!success || !hasPermission("android.permission.DUMP")) {
                ((MainActivity) activity).showOperationError(activity.getString(R.string.timeline_permission_failed, "DUMP", detail));
                render();
                return;
            }
            grantSecure.run();
        });
    }

    private void finishEnableRestartMonitor() {
        TimelineRestartMonitor.setEnabled(activity, true);
        try { GuardService.start(activity); TimelineRestartMonitor.check(activity); }
        catch (Throwable error) { TimelineRestartMonitor.setEnabled(activity, false); }
        render();
    }

    void resume() {
        TimelineRecovery.ensureScheduled(activity);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        render();
    }

    void pause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    private void render() {
        boolean densityPending = TimelineDisplayDensity.hasPending(activity) || TimelineRecovery.hasPendingDensity(activity);
        activity.findViewById(R.id.timelineRestoreDensity).setVisibility(
                densityPending && !TimelineAccessibilityService.isRepairRunning() && !TimelineRecovery.isBusy()
                        ? View.VISIBLE : View.GONE);
        rendering = true;
        boolean enabled = TimelineRecovery.isEnabled(activity);
        boolean assistantEnabled = TimelineRecovery.isAssistantSwitchEnabled(activity);
        toggle.setChecked(enabled);
        restartToggle.setChecked(TimelineRestartMonitor.isEnabled(activity));
        String processStart = TimelineRestartMonitor.lastProcessStart(activity);
        restartProcessStart.setText(processStart.isEmpty()
                ? activity.getString(R.string.timeline_restart_process_unknown)
                : activity.getString(R.string.timeline_restart_process_start,
                    processStart));
        long restartRun = prefs.getLong("restart_monitor_last_run", 0);
        restartLastRun.setText(restartRun == 0
                ? activity.getString(R.string.timeline_restart_last_run_unknown)
                : activity.getString(R.string.timeline_restart_last_run,
                    formatDateTime(activity, restartRun)));
        assistantSwitch.setChecked(assistantEnabled);
        accessibilityDisableAfterUse.setChecked(TimelineRecovery.shouldDisableAccessibilityAfterUse(activity));
        rendering = false;

        String selectedPkg = TimelineRecovery.assistantPackage(activity);
        String selectedLabel = TimelineRecovery.resolveAssistantDisplayLabel(activity, selectedPkg);
        assistantPicker.setText(activity.getString(R.string.timeline_assistant_app_button, selectedLabel));
        assistantPicker.setVisibility(assistantEnabled ? View.VISIBLE : View.GONE);

        int minutes = TimelineRecovery.minuteOfDay(activity);
        Calendar when = Calendar.getInstance();
        when.set(Calendar.HOUR_OF_DAY, minutes / 60);
        when.set(Calendar.MINUTE, minutes % 60);
        time.setText(activity.getString(R.string.timeline_recovery_time,
                DateFormat.getTimeFormat(activity).format(when.getTime())));

        long startedAt = prefs.getLong(TimelineRecovery.LAST_RUN_AT, 0);
        if (startedAt == 0) {
            lastRun.setText(R.string.timeline_recovery_no_run);
        } else {
            Date date = new Date(startedAt);
            lastRun.setText(activity.getString(R.string.timeline_recovery_last_run,
                    DateFormat.getDateFormat(activity).format(date),
                    DateFormat.getTimeFormat(activity).format(date)));
        }

        int result = prefs.getInt(TimelineRecovery.RESULT, TimelineRecovery.NO_RESULT);
        boolean running = TimelineRecovery.isBusy() || TimelineAccessibilityService.isRepairRunning();
        runNow.setEnabled(!running && !densityPending);
        assistantRepairNow.setEnabled(!running);
        activity.findViewById(R.id.timelineAccessibilityRunNow).setEnabled(!running && !densityPending);
        int message = 0;
        switch (result) {
            case TimelineRecovery.RUNNING:
                message = running
                        ? R.string.timeline_recovery_running : R.string.timeline_recovery_restore_failed;
                break;
            case TimelineRecovery.UNAVAILABLE:
                message = enabled ? R.string.timeline_recovery_shizuku : R.string.timeline_recovery_failed;
                break;
            case ShizukuTimelineService.COMPLETED: message = R.string.timeline_recovery_done; break;
            case ShizukuTimelineService.FAILED: message = R.string.timeline_recovery_failed; break;
            case ShizukuTimelineService.RESTORE_FAILED: message = R.string.timeline_recovery_restore_failed; break;
        }
        boolean timedOut = TimelineRecovery.hasTimedOutRecovery();
        if (running && !timedOut) message = R.string.timeline_recovery_running;
        else if (!running && densityPending) message = R.string.timeline_recovery_restore_failed;
        else if (!running && TimelineRestartMonitor.isPending(activity)) message = R.string.timeline_restart_pending;
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
        boolean failed = result == ShizukuTimelineService.FAILED
                || result == ShizukuTimelineService.RESTORE_FAILED
                || result == TimelineRecovery.UNAVAILABLE
                || (result == TimelineRecovery.RUNNING && !running);
        log.setVisibility(failed && (!running || timedOut) ? View.VISIBLE : View.GONE);
    }

    static String formatDateTime(Activity activity, long millis) {
        Date date = new Date(millis);
        return DateFormat.getDateFormat(activity).format(date) + " " + DateFormat.getTimeFormat(activity).format(date);
    }
}
