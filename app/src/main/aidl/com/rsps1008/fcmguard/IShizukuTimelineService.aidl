package com.rsps1008.fcmguard;

interface IShizukuTimelineService {
    String recoverTimeline(boolean switchAssistant, String assistantPackage) = 1;
    String repairAssistant(String assistantPackage) = 2;
    String readGmsProcess() = 3;
    String readDisplayDensity() = 4;
    boolean restoreDisplayDensity(String snapshot) = 5;
    void destroy() = 16777114;
}
