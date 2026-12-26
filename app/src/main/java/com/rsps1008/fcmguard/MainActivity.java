package com.rsps1008.fcmguard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import java.util.List;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    public interface AurogonActionCallback { void onComplete(boolean success, String detail); }
    private static final String[] LANGUAGE_CODES = {
            "system", "en", "zh-CN", "zh-TW", "fr", "ja", "ko", "es", "pt", "de", "ru"
    };
    private NightProtectionUi nightUi;
    private TimelineRecoveryUi timelineUi;
    private PermissionCardUi permissionUi;
    private AlarmAllowListUi alarmAllowListUi;
    private EditText keyEdit;
    private EditText itemEdit;
    private TextView statusHeadline;
    private TextView statusText;
    private Button selfBatterySettings;
    private Button selfAutostartSettings;
    private TextView currentValueText;
    private TextView fcmAppsStatusText;
    private LinearLayout fcmAppsContainer;
    private ImageButton languageButton;
    private ImageButton sortButton;
    private Button scanFcmAppsBtn;
    private Button shizukuAccessBtn;
    private TextView shizukuAccessText;
    private View adbSecurityWarningPanel;
    private Button openDevOptionsBtn;
    private Switch protectionSwitch;
    private Switch notificationSwitch;
    private Switch locationHistorySwitch;
    private RadioGroup appearanceGroup;
    private boolean suppressSwitchCallbacks = false;
    private boolean suppressAppearanceCallbacks = false;
    private boolean notificationAccessPending = false;
    private boolean fcmListExpanded = false;
    private boolean fcmScanInFlight = false;
    private int fcmScanGeneration = 0;
    private int lastUiMode;
    private boolean pendingAurogonShizukuGrant = false;
    private List<FcmAppScanner.AppEntry> scannedFcmApps;
    private AutostartStatusReader.Status[] scannedFcmStatuses;
    private boolean[] scannedFcmStopped;
    private ShizukuAutostartManager shizukuAutostartManager;
    private final ExecutorService statusExecutor = Executors.newSingleThreadExecutor();
    private final Map<String, String> labelCache = new HashMap<>();
    private long labelCacheAt;
    private volatile int statusGeneration;
    private final Runnable loadStatus = () -> loadStatusInBackground(statusGeneration);
    ShizukuAutostartManager shizukuManager() {
        if (shizukuAutostartManager == null) shizukuAutostartManager = new ShizukuAutostartManager(this);
        return shizukuAutostartManager;
    }
    private final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            runnable.run();
        }, "fcmguard-scan");
        thread.setDaemon(true);
        return thread;
    });

    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionListener =
            (requestCode, grantResult) -> {
                if (PermissionCardUi.handles(requestCode)) {
                    if (permissionUi != null) permissionUi.onPermissionResult(requestCode, grantResult);
                    updateShizukuAccessUi();
                    return;
                }
                if (requestCode == TimelineRecoveryUi.REQUEST_CODE
                        || requestCode == TimelineRecoveryUi.MANUAL_REQUEST_CODE
                        || requestCode == TimelineRecoveryUi.ASSISTANT_REPAIR_REQUEST_CODE
                        || requestCode == TimelineRecoveryUi.RESTART_REQUEST_CODE
                        || requestCode == TimelineRecoveryUi.DENSITY_REQUEST_CODE
                        || requestCode == TimelineRecoveryUi.ACCESSIBILITY_REQUEST_CODE) {
                    if (timelineUi != null) timelineUi.onPermissionResult(requestCode, grantResult);
                    updateShizukuAccessUi();
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        if (fcmListExpanded) renderFcmAppStatuses();
                        recheckFcmAutostartStatuses();
                    }
                    return;
                }
                if (requestCode != ShizukuAutostartManager.REQUEST_CODE) return;
                updateShizukuAccessUi();
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    toast(getString(R.string.shizuku_access_granted));
                    if (pendingAurogonShizukuGrant) {
                        pendingAurogonShizukuGrant = false;
                        finishAurogonShizukuSetup();
                    }
                    if (fcmListExpanded) renderFcmAppStatuses();
                    recheckFcmAutostartStatuses();
                } else {
                    if (pendingAurogonShizukuGrant) pendingAurogonShizukuGrant = false;
                    toast(getString(R.string.shizuku_access_denied));
                }
            };

    private final Handler languageAnimationHandler = new Handler(Looper.getMainLooper());
    private final Runnable notificationAccessFollowUp = new Runnable() {
        @Override public void run() {
            if (!notificationAccessPending || !hasWindowFocus()) return;
            if (SettingsGuard.usePersistentNotification(MainActivity.this) &&
                    !GuardService.canShowPersistentNotification(MainActivity.this)) {
                notificationAccessPending = false;
                openNotificationSettings();
            } else {
                notificationAccessPending = false;
            }
        }
    };

    @Override protected void attachBaseContext(Context newBase) {
        Context localized = LocaleHelper.apply(newBase);
        super.attachBaseContext(ThemeHelper.apply(localized));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lastUiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        LocaleHelper.migrateLegacyPreference(this);
        configureFullEdgeToEdge();
        setContentView(R.layout.activity_main);
        DashboardCardOrder.apply(this);
        applySystemBarInsets();
        bindViews();
        loadConfigIntoFields();
        setupLanguagePicker();
        setupAppearance();
        setupSwitches();
        bindActions();
        permissionUi = new PermissionCardUi(this);
        nightUi = new NightProtectionUi(this, this::reconcileProtectionService);
        timelineUi = new TimelineRecoveryUi(this);
        alarmAllowListUi = new AlarmAllowListUi(this, this::reconcileProtectionService);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            shizukuManager();
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
        }
        updateShizukuAccessUi();
        if (TimelineRestartMonitor.ACTION_REPAIR.equals(getIntent().getAction()) && savedInstanceState == null) {
            getIntent().setAction(null);
            timelineUi.requestManualRun();
        } else if (TimelineRecovery.ACTION_RESTORE_DENSITY.equals(getIntent().getAction()) && savedInstanceState == null) {
            getIntent().setAction(null);
            timelineUi.requestDensityRestore();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        configureFullEdgeToEdge();
        nightUi.resume();
        timelineUi.resume();
        alarmAllowListUi.render();
        reconcileProtectionService();
        refreshStatus();
        updateShizukuAccessUi();
        recheckFcmAutostartStatuses();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        int nextUiMode = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean nightModeChanged = nextUiMode != lastUiMode;
        lastUiMode = nextUiMode;
        // In system appearance mode, rebuild with the newly selected night resources.
        // Explicit light/dark preferences are applied by ThemeHelper and remain fixed.
        if (nightModeChanged && ThemeHelper.MODE_SYSTEM.equals(ThemeHelper.getMode(this))) recreate();
    }

    @Override protected void onPause() {
        if (nightUi != null) nightUi.pause();
        if (timelineUi != null) timelineUi.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        fcmScanGeneration++;
        backgroundExecutor.shutdownNow();
        statusExecutor.shutdownNow();
        languageAnimationHandler.removeCallbacksAndMessages(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener);
            } catch (Throwable ignored) {}
        }
        if (shizukuAutostartManager != null) shizukuAutostartManager.close();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            configureFullEdgeToEdge();
            if (notificationAccessPending) {
                languageAnimationHandler.removeCallbacks(notificationAccessFollowUp);
                languageAnimationHandler.postDelayed(notificationAccessFollowUp, 250L);
            }
        }
    }

    private void bindDisclosure(int toggleId, int contentId) {
        ToggleButton toggle = findViewById(toggleId);
        View content = findViewById(contentId);
        toggle.setOnCheckedChangeListener((button, expanded) ->
                content.setVisibility(expanded ? View.VISIBLE : View.GONE));
    }

    private void bindViews() {
        bindDisclosure(R.id.protectionDetailsToggle, R.id.protectionDetails);
        bindDisclosure(R.id.aurogonDetailsToggle, R.id.aurogonDetails);
        bindDisclosure(R.id.alarmDetailsToggle, R.id.alarmDetails);
        bindDisclosure(R.id.timelineDetailsToggle, R.id.timelineDetails);
        bindDisclosure(R.id.advancedFieldsToggle, R.id.advancedFields);

        keyEdit = findViewById(R.id.keyEdit);
        itemEdit = findViewById(R.id.itemEdit);
        statusHeadline = findViewById(R.id.statusHeadline);
        statusText = findViewById(R.id.statusText);
        selfBatterySettings = findViewById(R.id.selfBatterySettings);
        selfAutostartSettings = findViewById(R.id.selfAutostartSettings);
        currentValueText = findViewById(R.id.currentValueText);
        fcmAppsStatusText = findViewById(R.id.fcmAppsStatusText);
        fcmAppsContainer = findViewById(R.id.fcmAppsContainer);
        languageButton = findViewById(R.id.languageButton);
        sortButton = findViewById(R.id.sortButton);
        scanFcmAppsBtn = findViewById(R.id.scanFcmAppsBtn);
        shizukuAccessBtn = findViewById(R.id.shizukuAccessBtn);
        shizukuAccessText = findViewById(R.id.shizukuAccessText);
        adbSecurityWarningPanel = findViewById(R.id.adbSecurityWarningPanel);
        openDevOptionsBtn = findViewById(R.id.openDevOptionsBtn);
        protectionSwitch = findViewById(R.id.protectionSwitch);
        notificationSwitch = findViewById(R.id.notificationSwitch);
        locationHistorySwitch = findViewById(R.id.locationHistorySwitch);
        appearanceGroup = findViewById(R.id.appearanceGroup);
    }

    private void loadConfigIntoFields() {
        String key = SettingsGuard.getConfiguredKey(this);
        String item = SettingsGuard.getConfiguredRequiredItem(this);
        if (!android.text.TextUtils.equals(keyEdit.getText(), key)) keyEdit.setText(key);
        if (!android.text.TextUtils.equals(itemEdit.getText(), item)) itemEdit.setText(item);
    }

    private void setupLanguagePicker() {
        sortButton.setOnClickListener(v -> DashboardCardOrder.show(this));
        languageButton.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    Intent intent = new Intent(
                            Settings.ACTION_APP_LOCALE_SETTINGS,
                            Uri.parse("package:" + getPackageName())
                    );
                    startActivity(intent);
                    return;
                } catch (Throwable ignored) {}
            }
            showLegacyLanguagePicker();
        });
    }

    private void showLegacyLanguagePicker() {
        String lang = LocaleHelper.getLanguage(this);
        int checked = 0;
        for (int i = 0; i < LANGUAGE_CODES.length; i++) {
            if (LANGUAGE_CODES[i].equals(lang)) {
                checked = i;
                break;
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setSingleChoiceItems(R.array.language_entries, checked, (d, which) -> {
                    if (which >= 0 && which < LANGUAGE_CODES.length) {
                        LocaleHelper.setLanguage(this, LANGUAGE_CODES[which]);
                    }
                    d.dismiss();
                    if (Build.VERSION.SDK_INT < 33) recreate();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
    }

    private void setupAppearance() {
        String mode = ThemeHelper.getMode(this);
        suppressAppearanceCallbacks = true;
        if (ThemeHelper.MODE_DARK.equals(mode)) {
            appearanceGroup.check(R.id.themeDark);
        } else if (ThemeHelper.MODE_LIGHT.equals(mode)) {
            appearanceGroup.check(R.id.themeLight);
        } else {
            appearanceGroup.check(R.id.themeSystem);
        }
        suppressAppearanceCallbacks = false;

        appearanceGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressAppearanceCallbacks) return;
            String next;
            if (checkedId == R.id.themeDark) next = ThemeHelper.MODE_DARK;
            else if (checkedId == R.id.themeLight) next = ThemeHelper.MODE_LIGHT;
            else next = ThemeHelper.MODE_SYSTEM;

            if (!next.equals(ThemeHelper.getMode(this))) {
                ThemeHelper.setMode(this, next);
                recreate();
            }
        });
    }

    private void setupSwitches() {
        suppressSwitchCallbacks = true;
        protectionSwitch.setChecked(SettingsGuard.isProtectionEnabled(this));
        notificationSwitch.setChecked(SettingsGuard.usePersistentNotification(this));
        locationHistorySwitch.setChecked(SettingsGuard.isLocationHistoryWhitelistEnabled(this));
        suppressSwitchCallbacks = false;

        protectionSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (suppressSwitchCallbacks) return;

            if (checked) {
                SettingsGuard.saveConfig(this, keyEdit.getText().toString(), itemEdit.getText().toString());
                if (!Settings.System.canWrite(this)) {
                    SettingsGuard.setProtectionEnabled(this, false);
                    suppressSwitchCallbacks = true;
                    protectionSwitch.setChecked(false);
                    suppressSwitchCallbacks = false;
                    toast(getString(R.string.permission_missing));
                    openWriteSettings();
                    refreshStatus();
                    return;
                }

                SettingsGuard.setProtectionEnabled(this, true);
                if (SettingsGuard.usePersistentNotification(this)) {
                    ensurePersistentNotificationAccess();
                }
                startProtectionService();
                SettingsGuard.Result result = SettingsGuard.repair(this);
                if (result.changed) FcmReconnect.kick(this);
                toast(getString(R.string.service_started));
            } else {
                SettingsGuard.setProtectionEnabled(this, false);
                reconcileProtectionService();
                toast(getString(R.string.service_stopped));
            }
            refreshStatus();
        });

        notificationSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (suppressSwitchCallbacks) return;
            SettingsGuard.setPersistentNotification(this, checked);
            if (checked) {
                ensurePersistentNotificationAccess();
            } else {
                notificationAccessPending = false;
                languageAnimationHandler.removeCallbacks(notificationAccessFollowUp);
            }
            reconcileProtectionService();
            refreshStatus();
        });

        locationHistorySwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (suppressSwitchCallbacks) return;
            if (checked && !Settings.System.canWrite(this)) {
                suppressSwitchCallbacks = true;
                locationHistorySwitch.setChecked(false);
                suppressSwitchCallbacks = false;
                toast(getString(R.string.permission_missing));
                openWriteSettings();
                refreshStatus();
                return;
            }
            SettingsGuard.saveConfig(this, keyEdit.getText().toString(), itemEdit.getText().toString());
            getSharedPreferences(SettingsGuard.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(SettingsGuard.PREF_LOCATION_HISTORY, checked).apply();
            if (checked) {
                SettingsGuard.Result result = SettingsGuard.repair(this);
                if (result.changed) FcmReconnect.kick(this);
                toast(result.message);
            }
            reconcileProtectionService();
            refreshStatus();
        });
    }

    private void bindActions() {
        selfBatterySettings.setOnClickListener(v -> {
            if (!HyperOsSettings.openBatterySettings(this, getPackageName(), getString(R.string.app_name))) {
                toast(getString(R.string.app_settings_unavailable));
            }
        });
        selfAutostartSettings.setOnClickListener(v -> {
            if (!HyperOsSettings.openAppPermissionEditor(this, getPackageName())
                    && !HyperOsSettings.openAutoStartManager(this)) {
                toast(getString(R.string.autostart_manager_unavailable));
            }
        });
        findViewById(R.id.saveBtn).setOnClickListener(v -> {
            SettingsGuard.saveConfig(this, keyEdit.getText().toString(), itemEdit.getText().toString());
            loadConfigIntoFields();
            reconcileProtectionService();
            toast(getString(R.string.saved));
            refreshStatus();
        });


        findViewById(R.id.repairBtn).setOnClickListener(v -> {
            runRepairAssistant();
        });

        findViewById(R.id.wakeBtn).setOnClickListener(v -> {
            FcmReconnect.kick(this);
            toast(getString(R.string.wake_sent));
            refreshStatus();
        });

        findViewById(R.id.diagBtn).setOnClickListener(v -> openFcmDiagnostics());
        scanFcmAppsBtn.setOnClickListener(v -> toggleFcmAppsList());
        findViewById(R.id.openAutostartBtn).setOnClickListener(v -> {
            if (!HyperOsSettings.openAutoStartManager(this)) {
                toast(getString(R.string.autostart_manager_unavailable));
            }
        });
        shizukuAccessBtn.setOnClickListener(v -> requestShizukuAccess());
        if (openDevOptionsBtn != null) {
            openDevOptionsBtn.setOnClickListener(v -> openDeveloperOptions());
        }
    }

    void runRepairAssistant() {
        SettingsGuard.saveConfig(this, keyEdit.getText().toString(), itemEdit.getText().toString());
        SettingsGuard.Result result = SettingsGuard.repair(this);
        if (result.changed) FcmReconnect.kick(this);
        toast(result.message);
        refreshStatus();
    }

    private void openDeveloperOptions() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            return;
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (Throwable ignored) {}
    }

    private void toggleFcmAppsList() {
        if (fcmScanInFlight) return;
        if (fcmListExpanded) {
            fcmScanGeneration++;
            fcmListExpanded = false;
            findViewById(R.id.fcmDetectionNote).setVisibility(View.GONE);
            fcmAppsContainer.setVisibility(View.GONE);
            fcmAppsStatusText.setVisibility(View.GONE);
            updateScanButton(false);
            return;
        }
        scanFcmApps();
    }

    private void scanFcmApps() {
        final int generation = ++fcmScanGeneration;
        final Context appContext = getApplicationContext();
        fcmScanInFlight = true;
        scanFcmAppsBtn.setEnabled(false);
        scanFcmAppsBtn.setText(R.string.scanning_fcm_apps);
        fcmAppsStatusText.setVisibility(View.GONE);
        try {
            backgroundExecutor.execute(() -> {
                List<FcmAppScanner.AppEntry> apps = FcmAppScanner.scan(appContext);
                AutostartStatusReader.Status[] statuses = readAutostartStatuses(appContext, apps);
                boolean[] stoppedStates = extractInitialStoppedStates(apps);
                runOnUiThread(() -> onFcmScanFinished(generation, apps, statuses, stoppedStates));
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            fcmScanInFlight = false;
            scanFcmAppsBtn.setEnabled(true);
            updateScanButton(false);
            fcmAppsStatusText.setVisibility(View.GONE);
        }
    }

    private void onFcmScanFinished(int generation, List<FcmAppScanner.AppEntry> apps,
                                   AutostartStatusReader.Status[] statuses, boolean[] stoppedStates) {
        if (isFinishing() || isDestroyed() || generation != fcmScanGeneration) return;
        fcmScanInFlight = false;
        scanFcmAppsBtn.setEnabled(true);
        scannedFcmApps = apps;
        scannedFcmStatuses = statuses;
        scannedFcmStopped = stoppedStates;
        fcmListExpanded = true;
        fcmAppsStatusText.setVisibility(View.VISIBLE);
        updateScanButton(true);
        if (apps.isEmpty()) {
            fcmAppsContainer.removeAllViews();
            fcmAppsContainer.setVisibility(View.GONE);
            fcmAppsStatusText.setText(R.string.no_fcm_apps);
            return;
        }
        renderFcmAppStatuses();
    }

    private void recheckFcmAutostartStatuses() {
        if (!fcmListExpanded || fcmScanInFlight || scannedFcmApps == null || scannedFcmApps.isEmpty()) return;
        final int generation = ++fcmScanGeneration;
        final List<FcmAppScanner.AppEntry> apps = scannedFcmApps;
        final Context appContext = getApplicationContext();
        try {
            backgroundExecutor.execute(() -> {
                AutostartStatusReader.Status[] statuses = readAutostartStatuses(appContext, apps);
                boolean[] stoppedStates = readStoppedStates(appContext, apps);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || generation != fcmScanGeneration || apps != scannedFcmApps) return;
                    if (Arrays.equals(statuses, scannedFcmStatuses)
                            && Arrays.equals(stoppedStates, scannedFcmStopped)) return;
                    scannedFcmStatuses = statuses;
                    scannedFcmStopped = stoppedStates;
                    renderFcmAppStatuses();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private static boolean[] extractInitialStoppedStates(List<FcmAppScanner.AppEntry> apps) {
        boolean[] stopped = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            stopped[i] = apps.get(i).stopped;
        }
        return stopped;
    }

    private static boolean[] readStoppedStates(Context context, List<FcmAppScanner.AppEntry> apps) {
        boolean[] stopped = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            stopped[i] = FcmAppScanner.isPackageStopped(context, apps.get(i).packageName);
        }
        return stopped;
    }

    private static AutostartStatusReader.Status[] readAutostartStatuses(Context context,
                                                                        List<FcmAppScanner.AppEntry> apps) {
        AutostartStatusReader.Status[] statuses = new AutostartStatusReader.Status[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            FcmAppScanner.AppEntry app = apps.get(i);
            statuses[i] = AutostartStatusReader.check(context, app.packageName, app.uid);
        }
        return statuses;
    }

    private void renderFcmAppStatuses() {
        if (scannedFcmApps == null || scannedFcmApps.isEmpty()) return;

        fcmAppsContainer.removeAllViews();
        int enabledCount = 0;
        int attentionCount = 0;
        int unknownCount = 0;
        boolean hasUnknown = false;
        int stoppedCount = 0;

        AutostartStatusReader.Status[] statuses = scannedFcmStatuses;
        boolean[] stoppedStates = scannedFcmStopped;
        if (statuses == null || statuses.length != scannedFcmApps.size()) return;
        for (int i = 0; i < scannedFcmApps.size(); i++) {
            boolean isStopped = stoppedStates != null && i < stoppedStates.length
                    ? stoppedStates[i] : scannedFcmApps.get(i).stopped;
            if (isStopped) stoppedCount++;
            AutostartStatusReader.Status status = statuses[i];
            if (status == AutostartStatusReader.Status.ENABLED) {
                if (isStopped) attentionCount++;
                else enabledCount++;
            } else if (status == AutostartStatusReader.Status.PARTIAL ||
                    status == AutostartStatusReader.Status.DISABLED) {
                attentionCount++;
            } else {
                if (isStopped) attentionCount++;
                else unknownCount++;
                hasUnknown = true;
            }
        }

        findViewById(R.id.fcmDetectionNote).setVisibility(hasUnknown ? View.VISIBLE : View.GONE);
        if (unknownCount == scannedFcmApps.size() && stoppedCount == 0 && !canManageAutostartWithShizuku()) {
            fcmAppsContainer.setVisibility(View.GONE);
            fcmAppsStatusText.setText(getString(
                    R.string.fcm_autostart_status_unavailable, scannedFcmApps.size()));
            return;
        }

        fcmAppsContainer.setVisibility(View.VISIBLE);
        fcmAppsStatusText.setText(getString(
                R.string.fcm_apps_status_summary,
                scannedFcmApps.size(), enabledCount, attentionCount, unknownCount));

        for (int i = 0; i < scannedFcmApps.size(); i++) {
            boolean isStopped = stoppedStates != null && i < stoppedStates.length
                    ? stoppedStates[i] : scannedFcmApps.get(i).stopped;
            addFcmAppRow(scannedFcmApps.get(i), statuses[i], isStopped);
        }
    }

    private void updateScanButton(boolean expanded) {
        if (scanFcmAppsBtn == null) return;
        if (expanded) {
            scanFcmAppsBtn.setText(R.string.collapse_fcm_apps);
            scanFcmAppsBtn.setTextColor(getResources().getColor(R.color.blue));
            scanFcmAppsBtn.setBackgroundResource(R.drawable.secondary_button_bg);
        } else {
            scanFcmAppsBtn.setText(R.string.scan_fcm_apps);
            scanFcmAppsBtn.setTextColor(Color.WHITE);
            scanFcmAppsBtn.setBackgroundResource(R.drawable.primary_button_bg);
        }
    }

    private void addFcmAppRow(
            FcmAppScanner.AppEntry app, AutostartStatusReader.Status autostartStatus, boolean isStopped) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

        TextView label = new TextView(this);
        label.setText(app.label);
        label.setTextColor(getResources().getColor(R.color.text_primary));
        label.setTextSize(14f);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);

        TextView packageName = new TextView(this);
        packageName.setText(app.packageName);
        packageName.setTextColor(getResources().getColor(R.color.text_secondary));
        packageName.setTextSize(10.5f);
        packageName.setMaxLines(1);
        packageName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        packageName.setPadding(0, dp(2), dp(8), 0);

        boolean highlightStoppedAsError = autostartStatus == AutostartStatusReader.Status.ENABLED;
        labels.addView(label);
        labels.addView(packageName);
        if (isStopped) {
            TextView stoppedNote = new TextView(this);
            stoppedNote.setText(canManageAutostartWithShizuku()
                    ? R.string.fcm_app_stopped_shizuku_hint : R.string.fcm_app_stopped_hint);
            stoppedNote.setTextColor(getResources().getColor(
                    highlightStoppedAsError ? R.color.red : R.color.text_secondary));
            stoppedNote.setTextSize(10.5f);
            stoppedNote.setPadding(0, dp(2), dp(8), 0);
            labels.addView(stoppedNote);
        }
        row.addView(labels, labelsParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setGravity(Gravity.END);

        if (isStopped) {
            TextView stoppedBadge = new TextView(this);
            stoppedBadge.setText(canManageAutostartWithShizuku()
                    ? R.string.fcm_app_unstop_action : R.string.fcm_app_stopped_badge);
            stoppedBadge.setTextColor(getResources().getColor(
                    highlightStoppedAsError ? R.color.badge_text_red : R.color.text_primary));
            stoppedBadge.setTextSize(11f);
            stoppedBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            stoppedBadge.setGravity(Gravity.CENTER);
            stoppedBadge.setMinWidth(dp(72));
            stoppedBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
            if (highlightStoppedAsError) {
                GradientDrawable stoppedBg = new GradientDrawable();
                stoppedBg.setColor(getResources().getColor(R.color.status_value_red_bg));
                stoppedBg.setCornerRadius(dp(12));
                stoppedBadge.setBackground(stoppedBg);
            } else {
                stoppedBadge.setBackgroundResource(R.drawable.secondary_button_bg);
            }
            stoppedBadge.setClickable(true);
            stoppedBadge.setFocusable(true);
            stoppedBadge.setContentDescription(getString(canManageAutostartWithShizuku()
                    ? R.string.fcm_app_unstop_action : R.string.shizuku_open_app_settings));
            stoppedBadge.setOnClickListener(v -> unstopAppWithShizuku(app));
            LinearLayout.LayoutParams stoppedParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            stoppedParams.bottomMargin = dp(4);
            actions.addView(stoppedBadge, stoppedParams);
        }

        TextView badge = new TextView(this);
        badge.setText(autostartStatusText(autostartStatus));
        badge.setTextColor(getResources().getColor(autostartStatusTextColor(autostartStatus)));
        badge.setTextSize(11.5f);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setMinWidth(dp(72));
        badge.setPadding(dp(10), dp(6), dp(10), dp(6));
        badge.setBackground(makeStatusBadgeBackground(autostartStatus));
        boolean enable = autostartStatus != AutostartStatusReader.Status.ENABLED;
        badge.setClickable(true);
        badge.setFocusable(true);
        badge.setContentDescription(getString(canManageAutostartWithShizuku()
                ? (enable ? R.string.shizuku_enable_autostart : R.string.shizuku_disable_autostart)
                : R.string.shizuku_open_app_settings));
        badge.setOnClickListener(v -> setAutostartWithShizuku(app, enable));
        actions.addView(badge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        row.addView(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        fcmAppsContainer.addView(row);

        View divider = new View(this);
        divider.setBackgroundColor(getResources().getColor(R.color.divider));
        fcmAppsContainer.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private int autostartStatusText(AutostartStatusReader.Status status) {
        if (status == AutostartStatusReader.Status.ENABLED) return R.string.autostart_enabled;
        if (status == AutostartStatusReader.Status.PARTIAL) return R.string.autostart_partial;
        if (status == AutostartStatusReader.Status.DISABLED) return R.string.autostart_disabled;
        return R.string.autostart_unknown;
    }

    private int autostartStatusTextColor(AutostartStatusReader.Status status) {
        if (status == AutostartStatusReader.Status.ENABLED) return R.color.badge_text_green;
        if (status == AutostartStatusReader.Status.PARTIAL) return R.color.badge_text_yellow;
        if (status == AutostartStatusReader.Status.DISABLED) return R.color.badge_text_red;
        return R.color.badge_text_neutral;
    }

    private GradientDrawable makeStatusBadgeBackground(AutostartStatusReader.Status status) {
        int color;
        if (status == AutostartStatusReader.Status.ENABLED) {
            color = R.color.status_value_green_bg;
        } else if (status == AutostartStatusReader.Status.PARTIAL) {
            color = R.color.status_value_yellow_bg;
        } else if (status == AutostartStatusReader.Status.DISABLED) {
            color = R.color.status_value_red_bg;
        } else {
            color = R.color.status_value_neutral_bg;
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(getResources().getColor(color));
        background.setCornerRadius(dp(12));
        return background;
    }

    private boolean canManageAutostartWithShizuku() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                shizukuAutostartManager != null && ShizukuAutostartManager.hasPermission();
    }

    private void requestShizukuAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            toast(getString(R.string.shizuku_not_supported));
            return;
        }
        ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission();
        if (state == ShizukuAutostartManager.RequestState.GRANTED) {
            updateShizukuAccessUi();
            if (fcmListExpanded && scannedFcmApps != null && !scannedFcmApps.isEmpty()) {
                renderFcmAppStatuses();
            }
        } else if (state == ShizukuAutostartManager.RequestState.NOT_RUNNING) {
            if (!openShizukuApp()) toast(getString(R.string.shizuku_not_running));
        } else if (state == ShizukuAutostartManager.RequestState.UNSUPPORTED) {
            toast(getString(R.string.shizuku_not_supported));
        } else if (state == ShizukuAutostartManager.RequestState.DENIED) {
            toast(getString(R.string.shizuku_access_denied));
        }
    }

    /** Opens the manager UI only; never starts its daemon or enables debugging. */
    private boolean openShizukuApp() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launch == null) return false;
            startActivity(launch);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void updateShizukuAccessUi() {
        if (shizukuAccessBtn == null || shizukuAccessText == null) return;
        boolean adbLimited = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            shizukuAccessBtn.setEnabled(false);
            shizukuAccessBtn.setText(R.string.shizuku_unavailable);
            shizukuAccessText.setText(R.string.shizuku_not_supported);
        } else if (ShizukuAutostartManager.hasPermission()) {
            adbLimited = ShizukuAutostartManager.isAdbPermissionLimited();
            shizukuAccessBtn.setEnabled(true);
            shizukuAccessBtn.setText(R.string.shizuku_connected);
            shizukuAccessText.setText(R.string.shizuku_connected_summary);
        } else if (ShizukuAutostartManager.isBinderReady()) {
            shizukuAccessBtn.setEnabled(true);
            shizukuAccessBtn.setText(R.string.shizuku_grant_access);
            shizukuAccessText.setText(R.string.shizuku_access_summary);
        } else {
            shizukuAccessBtn.setEnabled(true);
            shizukuAccessBtn.setText(R.string.shizuku_unavailable);
            shizukuAccessText.setText(R.string.shizuku_not_running);
        }
        if (adbSecurityWarningPanel != null) {
            adbSecurityWarningPanel.setVisibility(adbLimited ? View.VISIBLE : View.GONE);
        }
    }

    private void unstopAppWithShizuku(FcmAppScanner.AppEntry app) {
        if (!canManageAutostartWithShizuku()) {
            if (!HyperOsSettings.openAppDetails(this, app.packageName)) {
                toast(getString(R.string.app_settings_unavailable));
            }
            return;
        }
        if (ShizukuAutostartManager.isAdbPermissionLimited()) {
            toast(getString(R.string.adb_permission_limited_toast));
            openDeveloperOptions();
            return;
        }
        shizukuAutostartManager.unstopPackage(app.packageName, (success, detail) -> {
            if (isFinishing() || isDestroyed()) return;
            if (!success) {
                showOperationError(getString(R.string.fcm_app_unstop_failed, detail));
                return;
            }
            boolean stillStopped = FcmAppScanner.isPackageStopped(this, app.packageName);
            toast(getString(stillStopped ? R.string.shizuku_change_unverified : R.string.fcm_app_unstop_done));
            recheckFcmAutostartStatuses();
        });
    }

    private void setAutostartWithShizuku(FcmAppScanner.AppEntry app, boolean enabled) {
        if (!canManageAutostartWithShizuku()) {
            if (!HyperOsSettings.openAppDetails(this, app.packageName)) {
                toast(getString(R.string.app_settings_unavailable));
            }
            return;
        }
        if (ShizukuAutostartManager.isAdbPermissionLimited()) {
            toast(getString(R.string.adb_permission_limited_toast));
            openDeveloperOptions();
            return;
        }
        shizukuAutostartManager.setAutostart(app.packageName, enabled, (success, detail) -> {
            if (isFinishing() || isDestroyed()) return;
            if (!success) {
                showOperationError(getString(R.string.shizuku_change_failed, detail));
                return;
            }
            AutostartStatusReader.Status status = AutostartStatusReader.check(this, app.packageName, app.uid);
            if ((enabled && status == AutostartStatusReader.Status.ENABLED) ||
                    (!enabled && status == AutostartStatusReader.Status.DISABLED)) {
                toast(getString(R.string.shizuku_change_verified));
            } else {
                toast(getString(R.string.shizuku_change_unverified));
            }
            recheckFcmAutostartStatuses();
            if (GuardService.hasEnabledProtection(this)) reconcileProtectionService();
        });
    }

    private void reconcileProtectionService() {
        NightFcmProtection night = NightFcmProtection.get(this);
        if (GuardService.hasEnabledProtection(this)) startProtectionService();
        else if (night.isInitialized()) stopService(new Intent(this, GuardService.class));
    }

    public void setupAurogonPermission() {
        pendingAurogonShizukuGrant = true;
        if (!ShizukuAutostartManager.isBinderReady()) {
            pendingAurogonShizukuGrant = false;
            if (!openShizukuApp()) toast(getString(R.string.aurogon_shizuku_unavailable));
            else toast(getString(R.string.aurogon_start_shizuku_first));
            return;
        }
        if (!ShizukuAutostartManager.hasPermission()) {
            ShizukuAutostartManager.RequestState state = ShizukuAutostartManager.requestPermission();
            if (state == ShizukuAutostartManager.RequestState.REQUESTED) return;
            if (state == ShizukuAutostartManager.RequestState.GRANTED) finishAurogonShizukuSetup();
            else {
                pendingAurogonShizukuGrant = false;
                toast(getString(state == ShizukuAutostartManager.RequestState.DENIED
                        ? R.string.shizuku_access_denied : R.string.aurogon_shizuku_unavailable));
            }
            return;
        }
        finishAurogonShizukuSetup();
    }

    private void finishAurogonShizukuSetup() {
        if (AurogonProtection.hasSecureSettingsPermission(this)) {
            toast(getString(R.string.aurogon_secure_settings_granted));
            reconcileProtectionService();
            refreshStatus();
            if (nightUi != null) nightUi.refresh();
            return;
        }
        if (shizukuAutostartManager == null) {
            toast(getString(R.string.aurogon_shizuku_unavailable));
            return;
        }
        if (ShizukuAutostartManager.isAdbPermissionLimited()) {
            toast(getString(R.string.adb_permission_limited_toast));
            updateShizukuAccessUi();
            openDeveloperOptions();
            return;
        }
        shizukuAutostartManager.grantSecureSettings(getPackageName(), (success, detail) -> {
            if (isFinishing() || isDestroyed()) return;
            boolean verified = success && AurogonProtection.hasSecureSettingsPermission(this);
            if (verified) toast(getString(R.string.aurogon_secure_settings_granted));
            else showOperationError(getString(R.string.aurogon_secure_settings_failed, detail));
            refreshStatus();
            if (verified) reconcileProtectionService();
            if (nightUi != null) nightUi.refresh();
        });
    }

    public void clearAurogonSetting(AurogonActionCallback callback) {
        new Thread(() -> {
            AurogonProtection.ClearResult result = AurogonProtection.clearSettings(this);
            new Handler(Looper.getMainLooper()).post(() -> {
                refreshStatus();
                if (nightUi != null) nightUi.refresh();
                callback.onComplete(result.verified, result.error);
            });
        }, "fcmguard-aurogon-clear").start();
    }

    public void syncAurogonNow(AurogonActionCallback callback) {
        new Thread(() -> {
            AurogonProtection.SyncOutcome result = AurogonProtection.syncCurrentAutostartApps(this);
            new Handler(Looper.getMainLooper()).post(() -> {
                refreshStatus();
                if (nightUi != null) nightUi.refresh();
                callback.onComplete(result.verified, result.verified
                        ? String.valueOf(result.packageCount) : result.error);
            });
        }, "fcmguard-aurogon-sync-now").start();
    }

    private void startProtectionService() {
        try {
            GuardService.start(this);
        } catch (Throwable t) {
            NightFcmProtection.get(this).serviceFailure(t);
            toast(t.getClass().getSimpleName());
        }
    }

    private void ensurePersistentNotificationAccess() {
        boolean createdNow = GuardService.ensureNotificationChannel(this);
        if (GuardService.canShowPersistentNotification(this)) {
            notificationAccessPending = false;
            return;
        }

        notificationAccessPending = true;
        languageAnimationHandler.removeCallbacks(notificationAccessFollowUp);
        if (createdNow) {
            languageAnimationHandler.postDelayed(notificationAccessFollowUp, 900L);
        } else {
            notificationAccessPending = false;
            openNotificationSettings();
        }
    }

    private void openNotificationSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent = new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())
                );
            }
            startActivity(intent);
        } catch (Throwable ignored) {}
    }

    void openWriteSettings() {
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:" + getPackageName())
        );
        try { startActivity(intent); }
        catch (Throwable error) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)); }
            catch (Throwable fallbackError) { toast(getString(R.string.permission_settings_unavailable)); }
        }
    }

    private void openFcmDiagnostics() {
        String[] knownActivities = {
                "com.google.android.gms.gcm.GcmDiagnostics",
                "com.google.android.gms.gtalkservice.diagnostics.GTalkServiceDiagnostics"
        };
        for (String className : knownActivities) {
            if (startGooglePlayServicesActivity(className)) return;
        }

        try {
            PackageInfo info = getPackageManager().getPackageInfo(
                    "com.google.android.gms", PackageManager.GET_ACTIVITIES);
            if (info.activities != null) {
                for (ActivityInfo activity : info.activities) {
                    String name = activity.name;
                    if (name == null) continue;
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if ((lower.contains("gcm") || lower.contains("fcm") || lower.contains("gtalk")) &&
                            lower.contains("diagnostic")) {
                        if (startGooglePlayServicesActivity(name)) return;
                    }
                }
            }
        } catch (Throwable ignored) {}

        toast(getString(R.string.diagnostics_unavailable));
    }

    private boolean startGooglePlayServicesActivity(String className) {
        try {
            Intent intent = new Intent();
            intent.setClassName("com.google.android.gms", className);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void refreshStatus() {
        if (isFinishing() || isDestroyed()) return;
        statusGeneration++;
        languageAnimationHandler.removeCallbacks(loadStatus);
        languageAnimationHandler.post(loadStatus);
    }

    private void loadStatusInBackground(int generation) {
        if (statusExecutor.isShutdown()) return;
        statusExecutor.execute(() -> {
            if (generation != statusGeneration) return;
            boolean writable = false;
            String value = null;
            AutostartStatusReader.Status autostart = AutostartStatusReader.Status.UNKNOWN;
            try { writable = Settings.System.canWrite(this); } catch (Throwable ignored) { }
            try { value = SettingsGuard.read(this); } catch (Throwable ignored) { }
            try { autostart = AutostartStatusReader.check(this, getPackageName()); } catch (Throwable ignored) { }
            final boolean canWrite = writable;
            final String current = value;
            final AutostartStatusReader.Status selfAutostart = autostart;
            final CharSequence whitelist = buildWhitelistValue(current);
            languageAnimationHandler.post(() -> {
                if (!isFinishing() && !isDestroyed() && generation == statusGeneration) {
                    renderStatus(canWrite, current, selfAutostart, whitelist);
                }
            });
        });
    }

    private void renderStatus(boolean canWrite, String current,
            AutostartStatusReader.Status selfAutostart, CharSequence whitelistValue) {
        boolean enabled = SettingsGuard.isProtectionEnabled(this);
        boolean notification = SettingsGuard.usePersistentNotification(this);
        boolean present = SettingsGuard.hasRequiredItem(this, current);
        String ownPackage = getPackageName();
        boolean selfWhitelisted = SettingsGuard.containsPackage(current, ownPackage);
        boolean selfAutostartOff = selfAutostart == AutostartStatusReader.Status.DISABLED
                || selfAutostart == AutostartStatusReader.Status.PARTIAL;
        boolean selfOk = selfWhitelisted && !selfAutostartOff;
        selfBatterySettings.setVisibility(selfWhitelisted ? View.GONE : View.VISIBLE);
        selfAutostartSettings.setVisibility(selfAutostartOff ? View.VISIBLE : View.GONE);

        suppressSwitchCallbacks = true;
        protectionSwitch.setChecked(enabled);
        notificationSwitch.setChecked(notification);
        locationHistorySwitch.setChecked(SettingsGuard.isLocationHistoryWhitelistEnabled(this));
        suppressSwitchCallbacks = false;

        if (enabled && canWrite && present && selfOk) {
            statusHeadline.setText(R.string.status_protected);
            statusHeadline.setTextColor(getResources().getColor(R.color.green));
        } else if (canWrite && present && selfOk) {
            statusHeadline.setText(R.string.status_ready);
            statusHeadline.setTextColor(getResources().getColor(R.color.blue));
        } else {
            statusHeadline.setText(R.string.status_attention);
            statusHeadline.setTextColor(getResources().getColor(R.color.red));
        }

        SpannableStringBuilder status = new SpannableStringBuilder();
        appendStatusValueLine(
                status,
                canWrite ? getString(R.string.status_granted) : getString(R.string.status_not_granted),
                canWrite ? R.color.status_value_green_bg : R.color.status_value_red_bg
        );
        status.append('\n');
        appendStatusValueLine(
                status,
                present ? getString(R.string.present_yes) : getString(R.string.present_no),
                present ? R.color.status_value_green_bg : R.color.status_value_red_bg
        );
        status.append('\n');
        appendStatusValueLine(
                status,
                enabled ? getString(R.string.status_enabled) : getString(R.string.status_disabled),
                enabled ? R.color.status_value_green_bg : R.color.status_value_yellow_bg
        );
        status.append('\n');
        boolean foregroundMode = notification && GuardService.hasEnabledProtection(this);
        boolean notificationVisible = foregroundMode && GuardService.canShowPersistentNotification(this);
        int notificationMode = !foregroundMode
                ? R.string.notification_mode_quiet
                : notificationVisible ? R.string.notification_mode_foreground
                : R.string.notification_mode_hidden;
        appendStatusValueLine(
                status,
                getString(notificationMode),
                foregroundMode ? R.color.status_value_green_bg : R.color.status_value_yellow_bg
        );

        boolean aurogonEnabled = AurogonProtection.isAutoSyncEnabled(this);
        status.append('\n');
        appendStatusValueLine(status, getString(R.string.status_label_value, getString(R.string.aurogon_title),
                        getString(aurogonEnabled ? R.string.status_enabled_value : R.string.status_disabled_value)),
                aurogonEnabled ? R.color.status_value_green_bg : R.color.status_value_yellow_bg);

        boolean alarmEnabled = AlarmAllowListProtection.isAutoSyncEnabled(this);
        status.append('\n');
        appendStatusValueLine(status, getString(R.string.status_label_value, getString(R.string.status_aurogon_alarm_label),
                        getString(alarmEnabled ? R.string.status_enabled_value : R.string.status_disabled_value)),
                alarmEnabled ? R.color.status_value_green_bg : R.color.status_value_yellow_bg);

        NightFcmProtection nightProtection = NightFcmProtection.get(this);
        boolean nightEnabled = nightProtection.isEnabled();
        status.append('\n');
        appendStatusValueLine(status, getString(R.string.status_label_value, getString(R.string.status_hyperos4_night_label),
                        getString(nightEnabled ? R.string.status_enabled_value : R.string.status_disabled_value)),
                nightEnabled ? R.color.status_value_green_bg : R.color.status_value_yellow_bg);

        statusText.setText(status);
        if (!android.text.TextUtils.equals(currentValueText.getText(), whitelistValue)) {
            currentValueText.setText(whitelistValue);
        }
        refreshPermissionCard();
    }

    void refreshPermissionCard() {
        if (permissionUi != null) permissionUi.render();
    }

    void refreshProtectionStatusCard() { refreshStatus(); }

    private void appendStatusValueLine(SpannableStringBuilder out, String text, int backgroundColorRes) {
        int lineStart = out.length();
        out.append(text);
        int lineEnd = out.length();

        int separator = Math.max(text.lastIndexOf(':'), text.lastIndexOf('：'));
        int valueOffset = separator >= 0 ? separator + 1 : 0;
        while (valueOffset < text.length() && Character.isWhitespace(text.charAt(valueOffset))) {
            valueOffset++;
        }
        int valueStart = lineStart + valueOffset;
        if (valueStart >= lineEnd) return;

        out.setSpan(
                new BackgroundColorSpan(getResources().getColor(backgroundColorRes)),
                valueStart,
                lineEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        );
        out.setSpan(
                new ForegroundColorSpan(getResources().getColor(R.color.text_primary)),
                valueStart,
                lineEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        );
        out.setSpan(
                new StyleSpan(Typeface.BOLD),
                valueStart,
                lineEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        );
    }

    private CharSequence buildWhitelistValue(String current) {
        if (current == null || current.trim().isEmpty()) {
            SpannableStringBuilder missing = new SpannableStringBuilder(getString(R.string.missing_current));
            missing.setSpan(
                    new BackgroundColorSpan(getResources().getColor(R.color.status_value_red_bg)),
                    0,
                    missing.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            return missing;
        }

        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] packages = current.split(",");
        for (String raw : packages) {
            String packageName = raw.trim();
            if (packageName.isEmpty()) continue;
            if (out.length() > 0) out.append(", ");
            int start = out.length();
            out.append(getApplicationLabel(packageName));
            int end = out.length();

            int colorRes = packageChipColor(packageName);
            if (colorRes != 0) {
                out.setSpan(
                        new BackgroundColorSpan(getResources().getColor(colorRes)),
                        start,
                        end,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                out.setSpan(
                        new StyleSpan(Typeface.BOLD),
                        start,
                        end,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            }
        }
        return out;
    }

    private CharSequence getApplicationLabel(String packageName) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - labelCacheAt > 5 * 60_000L) { labelCache.clear(); labelCacheAt = now; }
        String cached = labelCache.get(packageName);
        if (cached != null) return cached;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(packageName, 0);
            CharSequence label = getPackageManager().getApplicationLabel(info.applicationInfo);
            if (label != null && !label.toString().trim().isEmpty()) {
                String name = label.toString().trim();
                labelCache.put(packageName, name);
                return name;
            }
        } catch (Throwable ignored) {}
        // Keep unknown or uninstalled entries identifiable when no app label exists.
        labelCache.put(packageName, packageName);
        return packageName;
    }

    private int packageChipColor(String packageName) {
        if ("com.google.android.gms".equals(packageName)
                || SettingsGuard.LOCATION_HISTORY_PACKAGE.equals(packageName)) {
            return R.color.status_value_blue_bg;
        }
        if (getPackageName().equals(packageName)) return R.color.status_value_purple_bg;
        return 0;
    }

    @SuppressWarnings("deprecation")
    private void configureFullEdgeToEdge() {
        Window window = getWindow();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            int translucent = WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                    | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION;
            int draws = WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
            if ((window.getAttributes().flags & (translucent | draws)) != draws) {
                window.setFlags(draws, translucent | draws);
            }
            if (window.getStatusBarColor() != Color.TRANSPARENT) window.setStatusBarColor(Color.TRANSPARENT);
            if (window.getNavigationBarColor() != Color.TRANSPARENT) window.setNavigationBarColor(Color.TRANSPARENT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (window.isStatusBarContrastEnforced()) window.setStatusBarContrastEnforced(false);
            if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
        }

        boolean dark = ThemeHelper.isDark(this);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!dark && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (!dark && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        View decor = window.getDecorView();
        if (decor.getSystemUiVisibility() != flags) decor.setSystemUiVisibility(flags);
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;

        final View root = findViewById(R.id.root);
        final View scroll = findViewById(R.id.scroll);
        final View content = findViewById(R.id.contentRoot);
        final int baseLeft = content.getPaddingLeft();
        final int baseRight = content.getPaddingRight();
        final int baseBottom = content.getPaddingBottom();
        final int extraBottom = dp(8);

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int bottom = Math.max(
                    insets.getSystemWindowInsetBottom(),
                    insets.getStableInsetBottom()
            );
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null) bottom = Math.max(bottom, cutout.getSafeInsetBottom());
            }

            content.setPadding(
                    baseLeft,
                    content.getPaddingTop(),
                    baseRight,
                    baseBottom + bottom + extraBottom
            );
            return insets;
        });
        root.requestApplyInsets();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    void showOperationError(String detail) {
        if (isFinishing() || isDestroyed()) return;
        toast(getString(R.string.operation_failed));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.operation_failed)
                .setMessage(detail)
                .setNeutralButton(android.R.string.copy, (d, w) -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                            getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText(null, detail));
                })
                .setPositiveButton(android.R.string.ok, null).show();
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
    }
}
