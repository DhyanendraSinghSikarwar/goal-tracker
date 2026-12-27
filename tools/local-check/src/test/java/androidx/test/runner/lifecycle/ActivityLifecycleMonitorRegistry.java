package androidx.test.runner.lifecycle;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class ActivityLifecycleMonitorRegistry {
    private static ActivityLifecycleMonitor it;
    public static void registerInstance(ActivityLifecycleMonitor m) { it = m; }
    public static ActivityLifecycleMonitor getInstance() { return it; }
}
