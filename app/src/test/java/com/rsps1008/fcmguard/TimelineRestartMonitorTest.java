package com.rsps1008.fcmguard;
import org.junit.Test;
import static org.junit.Assert.*;
public class TimelineRestartMonitorTest {
    @Test public void ownRepairExitDoesNotCreatePending() {
        assertFalse(TimelineMonitorPolicy.shouldMarkPending(false, 100, 160, 180));
        assertTrue(TimelineMonitorPolicy.shouldMarkPending(false, 100, 190, 180));
    }
    @Test public void pendingIsRetainedUntilHandled() {
        assertTrue(TimelineMonitorPolicy.shouldMarkPending(true, 100, 100, 180));
        assertFalse(TimelineMonitorPolicy.shouldMarkPending(false, 0, 190, 0));
    }
    @Test public void failedRepairUsesSixHourCooldown() {
        long time = 1000;
        assertTrue(TimelineMonitorPolicy.inRetryCooldown(time, time + 5 * 60 * 60 * 1000));
        assertFalse(TimelineMonitorPolicy.inRetryCooldown(time, time + 6 * 60 * 60 * 1000));
        assertFalse(TimelineMonitorPolicy.inRetryCooldown(0, time));
    }
}
