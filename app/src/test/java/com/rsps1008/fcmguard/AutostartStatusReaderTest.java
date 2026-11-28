package com.rsps1008.fcmguard;

import android.content.pm.ApplicationInfo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutostartStatusReaderTest {
    @Test public void userInstalledAppsAreIncluded() {
        assertTrue(AutostartStatusReader.isUserInstalledApp(0));
    }

    @Test public void systemAndUpdatedSystemAppsAreExcluded() {
        assertFalse(AutostartStatusReader.isUserInstalledApp(ApplicationInfo.FLAG_SYSTEM));
        assertFalse(AutostartStatusReader.isUserInstalledApp(
                ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP));
    }

    @Test public void stoppedFlagIsDetectedOnlyWhenPresent() {
        assertFalse(FcmAppScanner.isStoppedApp(0));
        assertTrue(FcmAppScanner.isStoppedApp(ApplicationInfo.FLAG_STOPPED));
    }

    @Test public void missingAutostartSwitchOpErrorIsToleratedOnlyFor10053() {
        assertTrue(ShizukuAutostartService.isMissingAutostartSwitchOp("EXIT_255:Error: Bad operation #10053"));
        assertTrue(ShizukuAutostartService.isMissingAutostartSwitchOp("EXIT_1:Unknown operation 10053"));
        assertFalse(ShizukuAutostartService.isMissingAutostartSwitchOp("EXIT_255:Error: Bad operation #10008"));
        assertFalse(ShizukuAutostartService.isMissingAutostartSwitchOp("EXIT_1:SecurityException"));
    }
}
