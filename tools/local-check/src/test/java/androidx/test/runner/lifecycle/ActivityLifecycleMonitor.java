package androidx.test.runner.lifecycle;

import android.app.Activity;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public interface ActivityLifecycleMonitor {
    Stage getLifecycleStageOf(Activity a);
    void addLifecycleCallback(ActivityLifecycleCallback c);
    void removeLifecycleCallback(ActivityLifecycleCallback c);
}
