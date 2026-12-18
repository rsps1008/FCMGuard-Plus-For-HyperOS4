package com.rsps1008.fcmguard;

import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Runs in Shizuku's user service process, whose identity is the user-selected
 * shell/root backend. The normal app process never receives that identity.
 */
public final class ShizukuAutostartService extends IShizukuAutostartService.Stub {
    private static final int OP_MIUI_AUTOSTART = 10008;
    private static final int OP_MIUI_AUTOSTART_SWITCH = 10053;

    @Override public String setAutostart(String packageName, boolean enabled) throws RemoteException {
        if (!isValidPackageName(packageName)) {
            return "INVALID_PACKAGE";
        }

        String mode = enabled ? "allow" : "ignore";
        String primary = runAppOps(packageName, OP_MIUI_AUTOSTART, mode);
        if (!"OK".equals(primary)) return primary;

        String secondary = runAppOps(packageName, OP_MIUI_AUTOSTART_SWITCH, mode);
        if (!"OK".equals(secondary) && !isMissingAutostartSwitchOp(secondary)) return secondary;
        runCommand("cmd", "appops", "write-settings");
        return "OK";
    }

    @Override public String grantSecureSettings(String packageName) throws RemoteException {
        if (!isValidPackageName(packageName))
            return "INVALID_PACKAGE";
        String result = runCommand("pm", "grant", packageName, "android.permission.WRITE_SECURE_SETTINGS");
        return result.startsWith("OK\n") ? "OK" : "GRANT_" + result;
    }

    @Override public String grantDump(String packageName) throws RemoteException {
        if (!isValidPackageName(packageName)) return "INVALID_PACKAGE";
        String result = runCommand("pm", "grant", packageName, "android.permission.DUMP");
        return result.startsWith("OK\n") ? "OK" : "GRANT_" + result;
    }

    @Override public String unstopPackage(String packageName) throws RemoteException {
        if (!isValidPackageName(packageName))
            return "INVALID_PACKAGE";
        String result = runCommand("cmd", "package", "unstop", "--user", "0", packageName);
        if (!result.startsWith("OK\n")) {
            result = runCommand("pm", "unstop", "--user", "0", packageName);
        }
        return result.startsWith("OK\n") ? "OK" : "UNSTOP_" + result;
    }

    static boolean isMissingAutostartSwitchOp(String result) {
        if (result == null) return false;
        String lower = result.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("10053") && (lower.contains("bad operation") || lower.contains("unknown operation"));
    }

    private static boolean isValidPackageName(String packageName) {
        return packageName != null && packageName.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    }

    private String runAppOps(String packageName, int op, String mode) {
        String result = runCommand("cmd", "appops", "set", packageName, String.valueOf(op), mode);
        return result.startsWith("OK\n") ? "OK" : result;
    }

    private String runCommand(String... args) {
        try {
            Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
            String output = readLimited(process.getInputStream());
            int exit = process.waitFor();
            if (exit == 0) return "OK\n" + output;
            return "EXIT_" + exit + compact(output);
        } catch (Throwable t) { return "ERROR_" + t.getClass().getSimpleName(); }
    }

    private String readLimited(InputStream stream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[256];
        int remaining = 131072;
        int read;
        while (remaining > 0 && (read = stream.read(buffer, 0, Math.min(buffer.length, remaining))) != -1) {
            out.write(buffer, 0, read);
            remaining -= read;
        }
        return out.toString("UTF-8");
    }

    private String compact(String output) {
        if (output == null) return "";
        String text = output.trim().replaceAll("\\s+", " ");
        return text.isEmpty() ? "" : ":" + text;
    }

    /** Reserved Shizuku user-service lifecycle transaction. */
    @Override public void destroy() {
        System.exit(0);
    }
}
