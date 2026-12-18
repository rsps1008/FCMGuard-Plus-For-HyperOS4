package com.rsps1008.fcmguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;

import rikka.shizuku.Shizuku;

/** Main-process adapter for the optional Shizuku Autostart writer. */
public final class ShizukuAutostartManager {
    public static final int REQUEST_CODE = 42601;
    private static final String PERMISSION_GRANT_RUNTIME =
            "android.permission.GRANT_RUNTIME_PERMISSIONS";

    public interface Callback {
        void onComplete(boolean success, String detail);
    }

    private final Shizuku.UserServiceArgs args;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private IShizukuAutostartService service;
    private String pendingPackage;
    private boolean pendingEnabled;
    private Callback pendingCallback;
    private int pendingOperation;
    private int generation;
    private boolean running;
    private boolean closed;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (closed) { unbind(); return; }
            service = IShizukuAutostartService.Stub.asInterface(binder);
            runPending();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            generation++;
            running = false;
            completePending(false, "SERVICE_DISCONNECTED");
        }
    };

    public ShizukuAutostartManager(Context context) {
        args = new Shizuku.UserServiceArgs(new ComponentName(context, ShizukuAutostartService.class))
                .tag("fcmguard-autostart-v4")
                .version(4)
                .daemon(false)
                .processNameSuffix("fcmguard-autostart");
    }

    /**
     * True when Shizuku is authorized for this app, runs as ADB shell (not root),
     * and lacks GRANT_RUNTIME_PERMISSIONS — Xiaomi's "USB debugging (Security settings)" is off.
     */
    public static boolean isAdbPermissionLimited() {
        try {
            if (!hasPermission()) return false;
            if (Shizuku.getUid() == 0) return false;
            return Shizuku.checkRemotePermission(PERMISSION_GRANT_RUNTIME)
                    != PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isBinderReady() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            return isBinderReady() && !Shizuku.isPreV11() &&
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Requests explicit Shizuku consent when possible; the Activity owns the result listener. */
    public static RequestState requestPermission() {
        return requestPermission(REQUEST_CODE);
    }

    static RequestState requestPermission(int requestCode) {
        if (!isBinderReady()) return RequestState.NOT_RUNNING;
        try {
            if (Shizuku.isPreV11()) return RequestState.UNSUPPORTED;
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                return RequestState.GRANTED;
            }
            if (Shizuku.shouldShowRequestPermissionRationale()) return RequestState.DENIED;
            Shizuku.requestPermission(requestCode);
            return RequestState.REQUESTED;
        } catch (Throwable ignored) {
            return RequestState.NOT_RUNNING;
        }
    }

    public void setAutostart(String packageName, boolean enabled, Callback callback) {
        if (closed) { callback.onComplete(false, "CLOSED"); return; }
        if (!hasPermission()) {
            callback.onComplete(false, "PERMISSION_REQUIRED");
            return;
        }
        if (pendingCallback != null) {
            callback.onComplete(false, "BUSY");
            return;
        }
        pendingPackage = packageName;
        pendingEnabled = enabled;
        pendingCallback = callback;
        pendingOperation = 1;
        bindIfNeeded();
    }

    public void grantSecureSettings(String packageName, Callback callback) {
        if (closed) { callback.onComplete(false, "CLOSED"); return; }
        if (!hasPermission()) { callback.onComplete(false, "PERMISSION_REQUIRED"); return; }
        if (pendingCallback != null) { callback.onComplete(false, "BUSY"); return; }
        pendingPackage = packageName;
        pendingCallback = callback;
        pendingOperation = 2;
        bindIfNeeded();
    }

    public void grantDump(String packageName, Callback callback) {
        if (closed) { callback.onComplete(false, "CLOSED"); return; }
        if (!hasPermission()) { callback.onComplete(false, "PERMISSION_REQUIRED"); return; }
        if (pendingCallback != null) { callback.onComplete(false, "BUSY"); return; }
        pendingPackage = packageName;
        pendingCallback = callback;
        pendingOperation = 4;
        bindIfNeeded();
    }

    public void unstopPackage(String packageName, Callback callback) {
        if (closed) { callback.onComplete(false, "CLOSED"); return; }
        if (!hasPermission()) { callback.onComplete(false, "PERMISSION_REQUIRED"); return; }
        if (pendingCallback != null) { callback.onComplete(false, "BUSY"); return; }
        pendingPackage = packageName;
        pendingCallback = callback;
        pendingOperation = 3;
        bindIfNeeded();
    }

    private void bindIfNeeded() {
        if (service != null) {
            runPending();
            return;
        }
        try {
            Shizuku.bindUserService(args, connection);
        } catch (Throwable t) {
            completePending(false, "BIND_" + t.getClass().getSimpleName());
        }
    }

    private void runPending() {
        final IShizukuAutostartService active = service;
        final String packageName = pendingPackage;
        final boolean enabled = pendingEnabled;
        final int operation = pendingOperation;
        if (active == null || packageName == null || pendingCallback == null || running) return;
        running = true;
        final int request = ++generation;
        new Thread(() -> {
            String detail;
            try {
                String result;
                if (operation == 1) result = active.setAutostart(packageName, enabled);
                else if (operation == 2) result = active.grantSecureSettings(packageName);
                else if (operation == 3) result = active.unstopPackage(packageName);
                else if (operation == 4) result = active.grantDump(packageName);
                else result = "INVALID_OPERATION";
                detail = result;
            } catch (RemoteException e) {
                detail = "REMOTE_" + e.getClass().getSimpleName();
            } catch (Throwable t) {
                detail = "ERROR_" + t.getClass().getSimpleName();
            }
            String outcome = detail;
            mainHandler.post(() -> {
                if (request != generation) return;
                running = false;
                if (closed) { unbind(); return; }
                completePending("OK".equals(outcome), outcome);
            });
        }, "fcmguard-shizuku-autostart").start();
    }

    private void completePending(boolean success, String detail) {
        Callback callback = pendingCallback;
        pendingCallback = null;
        pendingPackage = null;
        pendingOperation = 0;
        if (callback != null) mainHandler.post(() -> callback.onComplete(success, detail));
    }

    public void close() {
        if (closed) return;
        closed = true;
        completePending(false, "CLOSED");
        if (!running) unbind();
    }

    private void unbind() {
        try {
            Shizuku.unbindUserService(args, connection, true);
        } catch (Throwable ignored) {}
        service = null;
    }

    public enum RequestState { GRANTED, REQUESTED, DENIED, NOT_RUNNING, UNSUPPORTED }
}
