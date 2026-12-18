package com.rsps1008.fcmguard;

final class TimelineMonitorPolicy {
    private static final long RETRY_COOLDOWN_MS = 6L * 60L * 60L * 1000L;
    static boolean shouldMarkPending(boolean alreadyPending, long baseline, long exitTime, long ownRun) {
        return alreadyPending || (baseline > 0 && exitTime > Math.max(baseline, ownRun));
    }
    static boolean inRetryCooldown(long failedAt, long now) {
        return failedAt > 0 && now >= failedAt && now - failedAt < RETRY_COOLDOWN_MS;
    }
}
