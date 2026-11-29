package com.rsps1008.fcmguard;

interface IShizukuTimelineService {
    String recoverTimeline(boolean switchAssistant, String assistantPackage) = 1;
    String repairAssistant(String assistantPackage) = 2;
    void destroy() = 16777114;
}
