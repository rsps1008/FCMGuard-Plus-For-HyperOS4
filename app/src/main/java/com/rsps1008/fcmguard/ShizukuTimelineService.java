package com.rsps1008.fcmguard;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Runs only the fixed Timeline recovery sequence in the consented Shizuku process. */
public final class ShizukuTimelineService extends IShizukuTimelineService.Stub {
    private Process recoveryProcess;

    private static boolean isRunning(Process process) {
        if (process == null) return false;
        try { process.exitValue(); return false; }
        catch (IllegalThreadStateException running) { return true; }
    }

    private static String densityCommand(String value) {
        Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/sh", "-c",
                    value == null ? "wm density" : "wm density \"$1\"", "density",
                    value == null ? "" : value).redirectErrorStream(true).start();
            Process child = process;
            FutureTask<String> task = new FutureTask<>(() -> {
                try (InputStream in = child.getInputStream()) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[512];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (bytes.size() + n > 8192) return null;
                        bytes.write(buffer, 0, n);
                    }
                    return child.waitFor() == 0 ? new String(bytes.toByteArray(), StandardCharsets.UTF_8) : null;
                }
            });
            Thread reader = new Thread(task, "timeline-density-command");
            reader.setDaemon(true);
            reader.start();
            return task.get(15, TimeUnit.SECONDS);
        } catch (Exception error) {
            if (process != null) process.destroy();
            return null;
        }
    }

    @Override public synchronized String readDisplayDensity() {
        if (isRunning(recoveryProcess)) return null;
        return DisplayDensitySnapshot.fromWmOutput(densityCommand(null));
    }

    @Override public synchronized boolean restoreDisplayDensity(String snapshot) {
        if (!DisplayDensitySnapshot.valid(snapshot) || isRunning(recoveryProcess)) return false;
        String current = readDisplayDensity();
        if (!DisplayDensitySnapshot.valid(current)
                || DisplayDensitySnapshot.physical(current) != DisplayDensitySnapshot.physical(snapshot)) return false;
        if (snapshot.equals(current)) return true;
        int override = DisplayDensitySnapshot.override(snapshot);
        if (densityCommand(override == 0 ? "reset" : Integer.toString(override)) == null) return false;
        return snapshot.equals(readDisplayDensity());
    }
    @Override public String readGmsProcess() {
        try {
            Process p = new ProcessBuilder("/system/bin/sh", "-c",
                    "pid=$(pidof com.google.android.gms) || exit 1; "
                    + "case $pid in *' '*) exit 1;; esac; "
                    + "cat /proc/sys/kernel/random/boot_id; awk '$1==\"btime\" {print $2}' /proc/stat; cat /proc/$pid/stat")
                    .redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] data = new byte[4096];
                int n;
                while ((n = in.read(data)) != -1) {
                    if (output.size() + n > 8192) { p.destroy(); return ""; }
                    output.write(data, 0, n);
                }
                if (p.waitFor() != 0) return "";
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return "";
        }
    }
    static final int COMPLETED = 0;
    static final int FAILED = 1;
    static final int RESTORE_FAILED = 2;
    private static final int EXECUTION_TIMEOUT_SECONDS = 165;
    private static final int RESTORE_GRACE_SECONDS = 85;
    private static final int PROCESS_TIMEOUT_SECONDS = EXECUTION_TIMEOUT_SECONDS + RESTORE_GRACE_SECONDS + 10;
    static final long BINDER_TIMEOUT_MS = (PROCESS_TIMEOUT_SECONDS + 15) * 1000L;

    private static final String RECOVER = """
            exec 3>&1
            exec >/dev/null 2>&1
            log() { printf '%s\\n' "$*" >&3; }
            switch_assistant=$1
            assistant_pkg=$2
            command -v timeout >/dev/null || exit 1
            step() {
                log "> $*"
                timeout -k 2 10 "$@"
                code=$?
                log "Exit: $code"
                return "$code"
            }
            [ "$(step am get-current-user)" = 0 ] || { log "Primary Android user required"; exit 1; }
            required_pkgs="com.google.android.apps.maps com.google.android.gms"
            if [ "$switch_assistant" = "1" ]; then
                case "$assistant_pkg" in ''|*[!a-zA-Z0-9_.]*) log "Invalid assistant package: $assistant_pkg"; exit 1;; esac
                required_pkgs="$required_pkgs com.google.android.googlequicksearchbox $assistant_pkg"
            fi
            for pkg in $required_pkgs; do
                step pm path --user 0 "$pkg" | grep -q '^package:' || { log "Required package unavailable: $pkg"; exit 1; }
            done
            launcher=$(step cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN \\
                -c android.intent.category.LAUNCHER -p com.google.android.apps.maps) || exit 1
            component=
            while IFS= read -r line; do
                case "$line" in com.google.android.apps.maps/?*) component=$line;; esac
            done <<EOF
            $launcher
            EOF
            case "$component" in ''|*[!a-zA-Z0-9_./$]*) log "Maps launcher unavailable"; exit 1;; esac

            size=$(step wm size) || exit 1
            physical_size=
            override_size=
            while IFS= read -r line; do
                case "$line" in
                    'Physical size: '*) physical_size=${line#*: };;
                    'Override size: '*) override_size=${line#*: };;
                esac
            done <<EOF
            $size
            EOF
            dimensions=${override_size:-$physical_size}
            case "$dimensions" in *x*) ;; *) exit 1;; esac
            width=${dimensions%x*}
            height=${dimensions#*x}
            case "$width" in ''|*[!0-9]*) exit 1;; esac
            case "$height" in ''|*[!0-9]*) exit 1;; esac
            shorter=$width
            if [ "$height" -lt "$width" ]; then shorter=$height; fi
            target=$((shorter * 160 / 640))
            [ "$target" -ge 72 ] || exit 1

            read_density() {
                density=$(step wm density) || return 1
                physical=
                override=
                while IFS= read -r line; do
                    case "$line" in
                        'Physical density: '*) physical=${line#*: };;
                        'Override density: '*) override=${line#*: };;
                    esac
                done <<EOF
            $density
            EOF
                case "$physical" in ''|*[!0-9]*) return 1;; esac
                case "$override" in *[!0-9]*) return 1;; esac
            }
            read_density || exit 1
            original=$override
            start_gms() {
                step am startservice --user 0 -a com.google.android.gms.common.service.START -n com.google.android.gms/.chimera.GmsApiService
            }
            set_google_assistant() {
                step cmd role add-role-holder --user 0 android.app.role.ASSISTANT com.google.android.googlequicksearchbox
            }
            gms_stopped=0
            assistant_switch_pending=0
            restore() {
                result=$?
                log "Cleanup (workflow exit: $result)"
                trap - EXIT
                trap '' HUP INT TERM
                if [ "$gms_stopped" = 1 ]; then start_gms >/dev/null 2>&1; fi
                if [ "$assistant_switch_pending" = 1 ]; then set_google_assistant >/dev/null 2>&1; fi
                step wm density "${original:-reset}" >/dev/null 2>&1 ||
                    step wm density "${original:-reset}" >/dev/null 2>&1 || exit 2
                read_density && [ "$override" = "$original" ] || { log "Original display density could not be verified"; exit 2; }
                log "Original display density verified"
                if [ "$result" = 0 ]; then
                    step am start --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1 ||
                        step input keyevent 3 >/dev/null 2>&1 || true
                fi
                exit "$result"
            }
            trap restore EXIT
            trap 'exit 1' HUP INT TERM
            step wm density "$target" || exit 1
            read_density && [ "${override:-$physical}" = "$target" ] || exit 1
            step am force-stop --user 0 com.google.android.apps.maps || exit 1
            gms_stopped=1
            step am force-stop --user 0 com.google.android.gms || exit 1
            if [ "$switch_assistant" = "1" ]; then
                assistant_switch_pending=1
                step cmd role add-role-holder --user 0 android.app.role.ASSISTANT "$assistant_pkg" || exit 1
            fi
            gms=$(start_gms 2>&1) || exit 1
            printf '%s\\n' "$gms" | grep -qiE 'error|exception|denial|not found|not allowed' &&
                { log "Android reported a GMS launch error"; exit 1; }
            gms_stopped=0
            if [ "$switch_assistant" = "1" ]; then
                set_google_assistant || exit 1
                assistant_switch_pending=0
            fi
            maps=$(step am start --user 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$component" 2>&1) || exit 1
            printf '%s\\n' "$maps" | grep -qiE 'error|exception|denial|not found|not allowed' &&
                { log "Android reported a Maps launch error"; exit 1; }
            log "Waiting 20 seconds"
            sleep 20 || exit 1
            exit 0
            """;

    private static final String REPAIR_ASSISTANT = """
            exec 3>&1
            exec >/dev/null 2>&1
            log() { printf '%s\\n' "$*" >&3; }
            assistant_pkg=$1
            case "$assistant_pkg" in ''|*[!a-zA-Z0-9_.]*) log "Invalid temporary assistant package"; exit 1;; esac
            current_user=$(am get-current-user 2>/dev/null)
            [ "$current_user" = 0 ] || { log "Primary Android user required"; exit 1; }
            for pkg in "$assistant_pkg" com.google.android.googlequicksearchbox; do
                pm path --user 0 "$pkg" 2>/dev/null | grep -q '^package:' || { log "Required assistant unavailable: $pkg"; exit 1; }
            done
            restore_google() {
                cmd role add-role-holder --user 0 android.app.role.ASSISTANT com.google.android.googlequicksearchbox
            }
            switched=0
            restore() {
                result=$?
                trap - EXIT
                if [ "$switched" = 1 ]; then restore_google >/dev/null 2>&1; fi
                exit "$result"
            }
            trap restore EXIT
            log "Switching assistant to $assistant_pkg"
            cmd role add-role-holder --user 0 android.app.role.ASSISTANT "$assistant_pkg" || exit 1
            switched=1
            temporary_holders=$(cmd role get-role-holders --user 0 android.app.role.ASSISTANT 2>/dev/null)
            printf '%s\\n' "$temporary_holders" | grep -Fxq "$assistant_pkg" || { log "Temporary assistant switch could not be verified"; exit 1; }
            log "Switching assistant back to Google"
            restore_google || exit 1
            google_holders=$(cmd role get-role-holders --user 0 android.app.role.ASSISTANT 2>/dev/null)
            printf '%s\\n' "$google_holders" | grep -Fxq com.google.android.googlequicksearchbox || { log "Google assistant restore could not be verified"; exit 1; }
            switched=0
            log "Assistant switch completed"
            exit 0
            """;

    static boolean isValidAssistantPackage(String packageName) {
        return packageName != null
                && !TimelineRecovery.GOOGLE_ASSISTANT_PACKAGE.equals(packageName)
                && packageName.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    }

    @Override public synchronized String recoverTimeline(boolean switchAssistant, String assistantPackage) {
        if (isRunning(recoveryProcess)) {
            return RESTORE_FAILED + "\nThe previous recovery is still restoring display density.";
        }
        String resolvedAssistant = assistantPackage == null ? "" : assistantPackage.trim();
        if (switchAssistant && !isValidAssistantPackage(resolvedAssistant)) {
            return FAILED + "\nInvalid temporary assistant package: " + resolvedAssistant + "\nProcess exit: 1";
        }
        Process process = null;
        DiagnosticLog log = new DiagnosticLog();
        try {
            // Signal the script first so its EXIT trap has time to restore density.
            process = new ProcessBuilder("/system/bin/sh", "-c",
                    "exec timeout -s TERM -k \"$1\" \"$2\" /system/bin/sh -c \"$3\" sh \"$4\" \"$5\"",
                    "timeline", String.valueOf(RESTORE_GRACE_SECONDS),
                    String.valueOf(EXECUTION_TIMEOUT_SECONDS), RECOVER,
                    switchAssistant ? "1" : "0",
                    switchAssistant ? resolvedAssistant : "").redirectErrorStream(true).start();
            recoveryProcess = process;
            InputStream output = process.getInputStream();
            FutureTask<Void> drain = new FutureTask<>(() -> {
                try (InputStream stream = output) {
                    byte[] buffer = new byte[1024];
                    int count;
                    while ((count = stream.read(buffer)) != -1) log.append(buffer, count);
                }
                return null;
            });
            Thread reader = new Thread(drain, "timeline-diagnostics");
            reader.setDaemon(true);
            reader.start();
            // Process.waitFor(timeout, unit) is unavailable on our oldest Android versions.
            FutureTask<Integer> exit = new FutureTask<>(process::waitFor);
            Thread waiter = new Thread(exit, "timeline-process");
            waiter.setDaemon(true);
            waiter.start();
            int result = exit.get(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            drain.get(2, TimeUnit.SECONDS);
            int status = result == COMPLETED || result == FAILED ? result : RESTORE_FAILED;
            return status + "\n" + log.text() + "\nProcess exit: " + result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RESTORE_FAILED + "\n" + log.text() + "\nExecution interrupted.";
        } catch (Exception e) {
            return RESTORE_FAILED + "\n" + log.text() + "\nExecution error: " + e.getClass().getSimpleName();
        }
        // The outer timeout owns termination. On an exceptional wait, leave it alive
        // so the script can finish its density restoration trap.
    }

    @Override public synchronized String repairAssistant(String assistantPackage) {
        String resolvedAssistant = assistantPackage == null ? "" : assistantPackage.trim();
        if (!isValidAssistantPackage(resolvedAssistant)) {
            return FAILED + "\nInvalid temporary assistant package: " + resolvedAssistant;
        }
        Process process = null;
        DiagnosticLog log = new DiagnosticLog();
        try {
            process = new ProcessBuilder("/system/bin/sh", "-c", REPAIR_ASSISTANT,
                    "assistant-repair", resolvedAssistant).redirectErrorStream(true).start();
            InputStream output = process.getInputStream();
            FutureTask<Void> drain = new FutureTask<>(() -> {
                try (InputStream stream = output) {
                    byte[] buffer = new byte[1024];
                    int count;
                    while ((count = stream.read(buffer)) != -1) log.append(buffer, count);
                }
                return null;
            });
            Thread reader = new Thread(drain, "assistant-repair-diagnostics");
            reader.setDaemon(true);
            reader.start();
            FutureTask<Integer> exit = new FutureTask<>(process::waitFor);
            Thread waiter = new Thread(exit, "assistant-repair-process");
            waiter.setDaemon(true);
            waiter.start();
            int result = exit.get(30, TimeUnit.SECONDS);
            drain.get(2, TimeUnit.SECONDS);
            return (result == 0 ? COMPLETED : FAILED) + "\n" + log.text() + "\nProcess exit: " + result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return FAILED + "\n" + log.text() + "\nExecution interrupted.";
        } catch (Exception e) {
            return FAILED + "\n" + log.text() + "\nExecution error: " + e.getClass().getSimpleName();
        } finally {
            if (process != null) process.destroy();
        }
    }

    private static final class DiagnosticLog {
        private static final int LIMIT = 8192;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        synchronized void append(byte[] buffer, int count) {
            bytes.write(buffer, 0, Math.min(count, LIMIT - bytes.size()));
        }

        synchronized String text() {
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @Override public synchronized void destroy() {
        if (isRunning(recoveryProcess)) return;
        System.exit(0);
    }
}
