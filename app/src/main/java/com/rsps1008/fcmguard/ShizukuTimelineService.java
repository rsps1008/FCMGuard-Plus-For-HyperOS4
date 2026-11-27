package com.rsps1008.fcmguard;

/** Runs only the fixed Timeline recovery sequence in the consented Shizuku process. */
public final class ShizukuTimelineService extends IShizukuTimelineService.Stub {
    static final int COMPLETED = 0;
    static final int FAILED = 1;
    static final int RESTORE_FAILED = 2;

    private static final String RECOVER = """
            command -v timeout >/dev/null || exit 1
            step() { timeout -k 2 10 "$@"; }
            [ "$(step am get-current-user)" = 0 ] || exit 1
            for pkg in com.google.android.apps.maps com.google.android.gms com.google.android.googlequicksearchbox; do
                step pm path --user 0 "$pkg" | grep -q '^package:' || exit 1
            done
            size=$(step wm size) || exit 1
            width=$(printf '%s\n' "$size" | awk '/^(Physical|Override) size:/ { split($3, size, "x"); width=size[1] } END { print width }')
            case "$width" in ''|*[!0-9]*) exit 1;; esac
            density=$(step wm density) || exit 1
            physical=$(printf '%s\n' "$density" | awk '/^Physical density:/ { print $3 }')
            [ -n "$physical" ] || exit 1
            original=$(printf '%s\n' "$density" | awk '/^Override density:/ { print $3 }')
            case "$original" in *[!0-9]*) exit 1;; esac
            target=$((width * 160 / 640))
            [ "$target" -ge 72 ] || exit 1
            start_gms() {
                step am startservice --user 0 -a com.google.android.gms.common.service.START -n com.google.android.gms/.chimera.GmsApiService
            }
            gms_stopped=0
            restore() {
                result=$?
                trap - EXIT
                trap '' HUP INT TERM
                if [ "$gms_stopped" = 1 ]; then start_gms >/dev/null 2>&1; fi
                step wm density "${original:-reset}" >/dev/null 2>&1 ||
                    step wm density "${original:-reset}" >/dev/null 2>&1 || exit 2
                restored=$(step wm density) || exit 2
                current=$(printf '%s\n' "$restored" | awk '/^Override density:/ { print $3 }')
                [ "$current" = "$original" ] || exit 2
                exit "$result"
            }
            trap restore EXIT
            trap 'exit 1' HUP INT TERM
            step wm density "$target" || exit 1
            applied=$(step wm density) || exit 1
            printf '%s\n' "$applied" | grep -qx "Override density: $target" || exit 1
            step am force-stop --user 0 com.google.android.apps.maps || exit 1
            gms_stopped=1
            step am force-stop --user 0 com.google.android.gms || exit 1
            step cmd role add-role-holder --user 0 android.app.role.ASSISTANT com.google.android.googlequicksearchbox || exit 1
            gms=$(start_gms 2>&1) || exit 1
            printf '%s\n' "$gms" | grep -qiE 'error|exception|denial|not found|not allowed' && exit 1
            gms_stopped=0
            maps=$(step am start --user 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.google.android.apps.maps 2>&1) || exit 1
            printf '%s\n' "$maps" | grep -qiE 'error|exception|denial|not found|not allowed' && exit 1
            sleep 20 || exit 1
            exit 0
            """;

    @Override public synchronized int recoverTimeline() {
        try {
            Process process = new ProcessBuilder("/system/bin/sh", "-c", RECOVER)
                    .redirectErrorStream(true).start();
            try (java.io.InputStream output = process.getInputStream()) {
                byte[] buffer = new byte[1024];
                while (output.read(buffer) != -1) {
                    // Drain command output without retaining device details.
                }
            }
            int result = process.waitFor();
            if (result == COMPLETED || result == FAILED) return result;
            return RESTORE_FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RESTORE_FAILED;
        } catch (Exception e) {
            return RESTORE_FAILED;
        }
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
