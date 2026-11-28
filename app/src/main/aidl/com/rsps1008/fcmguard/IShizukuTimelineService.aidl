package com.rsps1008.fcmguard;

interface IShizukuTimelineService {
    String recoverTimeline(boolean switchAssistant, String assistantPackage) = 1;
    void destroy() = 16777114;
}
