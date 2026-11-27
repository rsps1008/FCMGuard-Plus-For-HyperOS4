package com.rsps1008.fcmguard;

import android.app.Activity;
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

final class TimelineRecoveryUi {
    static final int REQUEST_CODE = 42602;

    private final Activity activity;
    private final Runnable serviceChanged;
    private final SharedPreferences prefs;
    private final Switch toggle;
    private final Button time;
    private final TextView status;
    private boolean rendering;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> render();

    TimelineRecoveryUi(Activity activity, Runnable serviceChanged) {
        this.activity = activity;
        this.serviceChanged = serviceChanged;
        prefs = TimelineRecovery.preferences(activity);
        toggle = activity.findViewById(R.id.timelineRecoverySwitch);
        time = activity.findViewById(R.id.timelineRecoveryTime);
        status = activity.findViewById(R.id.timelineRecoveryStatus);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            if (!checked) {
                setEnabled(false);
                return;
            }
            ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission(REQUEST_CODE);
            if (state == ShizukuAutostartManager.RequestState.GRANTED) {
                setEnabled(true);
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
                serviceChanged.run();
            }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(activity)).show();
        });
        render();
    }

    void onPermissionResult(int result) {
        if (result == PackageManager.PERMISSION_GRANTED && ShizukuAutostartManager.hasPermission()) {
            setEnabled(true);
        } else {
            Toast.makeText(activity, R.string.timeline_recovery_shizuku, Toast.LENGTH_LONG).show();
        }
    }

    private void setEnabled(boolean enabled) {
        TimelineRecovery.setEnabled(activity, enabled);
        render();
        serviceChanged.run();
    }

    void resume() {
        prefs.registerOnSharedPreferenceChangeListener(listener);
        render();
    }

    void pause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    private void render() {
        rendering = true;
        boolean enabled = TimelineRecovery.isEnabled(activity);
        toggle.setChecked(enabled);
        rendering = false;

        int minutes = TimelineRecovery.minuteOfDay(activity);
        Calendar when = Calendar.getInstance();
        when.set(Calendar.HOUR_OF_DAY, minutes / 60);
        when.set(Calendar.MINUTE, minutes % 60);
        time.setText(activity.getString(R.string.timeline_recovery_time,
                DateFormat.getTimeFormat(activity).format(when.getTime())));

        int message = 0;
        switch (prefs.getInt(TimelineRecovery.RESULT, TimelineRecovery.NO_RESULT)) {
            case TimelineRecovery.RUNNING:
                message = TimelineRecovery.isRunning()
                        ? R.string.timeline_recovery_running : R.string.timeline_recovery_restore_failed;
                break;
            case TimelineRecovery.UNAVAILABLE:
                if (enabled) message = R.string.timeline_recovery_shizuku;
                break;
            case ShizukuTimelineService.COMPLETED: message = R.string.timeline_recovery_done; break;
            case ShizukuTimelineService.FAILED: message = R.string.timeline_recovery_failed; break;
            case ShizukuTimelineService.RESTORE_FAILED: message = R.string.timeline_recovery_restore_failed; break;
        }
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
    }
}
