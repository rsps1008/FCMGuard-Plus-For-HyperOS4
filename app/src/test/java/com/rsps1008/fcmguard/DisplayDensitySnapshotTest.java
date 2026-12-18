package com.rsps1008.fcmguard;

import org.junit.Test;
import static org.junit.Assert.*;

public class DisplayDensitySnapshotTest {
    @Test public void preservesPhysicalAndOverride() {
        assertEquals("480:0", DisplayDensitySnapshot.fromWmOutput("Physical density: 480\n"));
        assertEquals("480:457", DisplayDensitySnapshot.fromWmOutput("Physical density: 480\nOverride density: 457\n"));
    }
    @Test public void rejectsAmbiguousOrUnsafeValues() {
        assertNull(DisplayDensitySnapshot.fromWmOutput("Override density: 457\n"));
        assertNull(DisplayDensitySnapshot.fromWmOutput("Physical density: 480\nOverride density: invalid"));
        assertNull(DisplayDensitySnapshot.fromWmOutput("Physical density: 480\nPhysical density: 480"));
        assertFalse(DisplayDensitySnapshot.valid("480:1;echo bad"));
        assertFalse(DisplayDensitySnapshot.valid("0:0"));
        assertFalse(DisplayDensitySnapshot.valid("480:4001"));
        assertTrue(DisplayDensitySnapshot.valid("480:0"));
    }
}
