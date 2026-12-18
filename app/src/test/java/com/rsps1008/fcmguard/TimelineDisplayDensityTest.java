package com.rsps1008.fcmguard;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class TimelineDisplayDensityTest {
    @Test public void preservesCustomDensity() {
        assertEquals(457, TimelineDisplayDensity.validatedOverride("457", 457, 480));
    }
    @Test public void acceptsDefaultDensityOnlyWhenConfirmed() {
        assertEquals(0, TimelineDisplayDensity.validatedOverride(null, 480, 480));
    }
    @Test(expected = IllegalStateException.class) public void refusesMissingCustomValue() {
        TimelineDisplayDensity.validatedOverride(null, 457, 480);
    }
    @Test(expected = IllegalStateException.class) public void refusesMismatchedValues() {
        TimelineDisplayDensity.validatedOverride("457", 480, 480);
    }
}
