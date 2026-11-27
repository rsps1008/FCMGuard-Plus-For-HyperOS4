package com.rsps1008.fcmguard;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Runs only the fixed Timeline recovery sequence in the consented Shizuku process. */
public final class ShizukuTimelineService extends IShizukuTimelineService.Stub {
    static final int COMPLETED = 0;
    static final int FAILED = 1;
    static final int RESTORE_FAILED = 2;
    private static final int EXECUTION_TIMEOUT_SECONDS = 165;
    private static final int RESTORE_GRACE_SECONDS = 85;
    private static final int PROCESS_TIMEOUT_SECONDS = EXECUTION_TIMEOUT_SECONDS + RESTORE_GRACE_SECONDS + 10;
    static final long BINDER_TIMEOUT_MS = (PROCESS_TIMEOUT_SECONDS + 15) * 1000L;

    private static final String RECOVER = """
            command -v timeout >/dev/null || exit 1
            step() { timeout -k 2 10 "$@"; }
            [ "$(step am get-current-user)" = 0 ] || exit 1
            for pkg in com.google.android.apps.maps com.google.android.gms com.google.android.googlequicksearchbox com.openai.chatgpt; do
                step pm path --user 0 "$pkg" | grep -q '^package:' || exit 1
            done
            launcher=$(step cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN \
                -c android.intent.category.LAUNCHER -p com.google.android.apps.maps) || exit 1
            component=
            while IFS= read -r line; do
                case "$line" in com.google.android.apps.maps/?*) component=$line;; esac
            done <<EOF
            $launcher
            EOF
            case "$component" in ''|*[!a-zA-Z0-9_./$]*) exit 1;; esac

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
                trap - EXIT
                trap '' HUP INT TERM
                if [ "$gms_stopped" = 1 ]; then start_gms >/dev/null 2>&1; fi
                if [ "$assistant_switch_pending" = 1 ]; then set_google_assistant >/dev/null 2>&1; fi
                step wm density "${original:-reset}" >/dev/null 2>&1 ||
                    step wm density "${original:-reset}" >/dev/null 2>&1 || exit 2
                read_density && [ "$override" = "$original" ] || exit 2
                exit "$result"
            }
            trap restore EXIT
            trap 'exit 1' HUP INT TERM
            step wm density "$target" || exit 1
            read_density && [ "${override:-$physical}" = "$target" ] || exit 1
            step am force-stop --user 0 com.google.android.apps.maps || exit 1
            gms_stopped=1
            step am force-stop --user 0 com.google.android.gms || exit 1
            assistant_switch_pending=1
            step cmd role add-role-holder --user 0 android.app.role.ASSISTANT com.openai.chatgpt || exit 1
            gms=$(start_gms 2>&1) || exit 1
            printf '%s\n' "$gms" | grep -qiE 'error|exception|denial|not found|not allowed' && exit 1
            gms_stopped=0
            set_google_assistant || exit 1
            assistant_switch_pending=0
            maps=$(step am start --user 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$component" 2>&1) || exit 1
            printf '%s\n' "$maps" | grep -qiE 'error|exception|denial|not found|not allowed' && exit 1
            sleep 20 || exit 1
            exit 0
            """;

    @Override public synchronized int recoverTimeline() {
        Process process = null;
        try {
            // Signal the script first so its EXIT trap has time to restore density.
            process = new ProcessBuilder("/system/bin/sh", "-c",
                    "exec timeout -s TERM -k \"$1\" \"$2\" /system/bin/sh -c \"$3\" >/dev/null 2>&1",
                    "timeline", String.valueOf(RESTORE_GRACE_SECONDS),
                    String.valueOf(EXECUTION_TIMEOUT_SECONDS), RECOVER).start();
            // Process.waitFor(timeout, unit) is unavailable on our oldest Android versions.
            FutureTask<Integer> exit = new FutureTask<>(process::waitFor);
            Thread waiter = new Thread(exit, "timeline-process");
            waiter.setDaemon(true);
            waiter.start();
            int result = exit.get(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (result == COMPLETED || result == FAILED) return result;
            return RESTORE_FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RESTORE_FAILED;
        } catch (Exception e) {
            return RESTORE_FAILED;
        } finally {
            if (process != null) process.destroy();
        }
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
