package com.rsps1008.fcmguard;

/** Validated output of wm density. Zero means the physical density has no override. */
final class DisplayDensitySnapshot {
    private DisplayDensitySnapshot() { }

    static String fromWmOutput(String output) {
        if (output == null) return null;
        int physical = 0, override = 0;
        boolean sawOverride = false;
        try {
            for (String line : output.split("\\r?\\n")) {
                line = line.trim();
                if (line.startsWith("Physical density:")) {
                    if (physical != 0) return null;
                    physical = positive(line.substring("Physical density:".length()).trim());
                } else if (line.startsWith("Override density:")) {
                    if (sawOverride) return null;
                    sawOverride = true;
                    override = positive(line.substring("Override density:".length()).trim());
                }
            }
            return physical == 0 ? null : physical + ":" + override;
        } catch (IllegalArgumentException invalid) { return null; }
    }

    static boolean valid(String snapshot) {
        if (snapshot == null || !snapshot.matches("[0-9]{1,4}:[0-9]{1,4}")) return false;
        String[] parts = snapshot.split(":");
        try {
            int physical = positive(parts[0]);
            int override = Integer.parseInt(parts[1]);
            return physical > 0 && override >= 0 && override <= 4000;
        } catch (IllegalArgumentException invalid) { return false; }
    }

    static int physical(String snapshot) { return Integer.parseInt(snapshot.split(":")[0]); }
    static int override(String snapshot) { return Integer.parseInt(snapshot.split(":")[1]); }

    private static int positive(String value) {
        if (!value.matches("[0-9]{1,4}")) throw new IllegalArgumentException();
        int number = Integer.parseInt(value);
        if (number <= 0 || number > 4000) throw new IllegalArgumentException();
        return number;
    }
}
