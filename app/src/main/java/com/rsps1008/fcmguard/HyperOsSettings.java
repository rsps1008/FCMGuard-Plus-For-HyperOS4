package com.rsps1008.fcmguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/** HyperOS/MIUI settings deep links with safe Android fallbacks. */
public final class HyperOsSettings {
    private HyperOsSettings() {}

    public static boolean openBatterySettings(Context context, String packageName, CharSequence label) {
        Intent implicit = new Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
                .putExtra("package_name", packageName)
                .putExtra("package_label", label);
        if (launch(context, implicit)) return true;

        Intent explicit = new Intent()
                .setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", packageName)
                .putExtra("package_label", label);
        if (launch(context, explicit)) return true;

        Intent securityCenter = new Intent()
                .setClassName("com.miui.securitycenter",
                        "com.miui.powercenter.legacypowerrank.PowerDetailActivity")
                .putExtra("package_name", packageName)
                .putExtra("iconPackage", packageName)
                .putExtra("title", label != null ? label.toString() : null)
                .putExtra("showMenus", false);
        return launch(context, securityCenter) || openAppDetails(context, packageName);
    }

    public static boolean openAutoStartManager(Context context) {
        Intent intent = new Intent("miui.intent.action.OP_AUTO_START");
        intent.addCategory(Intent.CATEGORY_DEFAULT);
        if (launch(context, intent)) return true;

        Intent explicit = new Intent();
        explicit.setComponent(new ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
        ));
        if (launch(context, explicit)) return true;

        return launch(context, new Intent(Settings.ACTION_APPLICATION_SETTINGS));
    }

    public static boolean openAppDetails(Context context, String packageName) {
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + packageName));
        details.addCategory(Intent.CATEGORY_DEFAULT);
        return launch(context, details);
    }

    public static boolean openAppPermissionEditor(Context context, String packageName) {
        String[] activityNames = {
                "com.miui.permcenter.permissions.PermissionsEditorActivity",
                "com.miui.permcenter.permissions.AppPermissionsEditorActivity"
        };

        for (String activityName : activityNames) {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("com.miui.securitycenter", activityName));
            intent.putExtra("extra_pkgname", packageName);
            intent.putExtra("package_name", packageName);
            if (launch(context, intent)) return true;
        }

        return openAppDetails(context, packageName);
    }

    private static boolean launch(Context context, Intent intent) {
        try {
            if (intent.resolveActivity(context.getPackageManager()) == null) return false;
            context.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
