package androidx.test.internal.runner.lifecycle;

import android.app.Activity;
import androidx.test.runner.lifecycle.*;
import java.util.*;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
    private final Map<Activity, Stage> stages = new WeakHashMap<>();
    public void signalLifecycleChange(Stage s, Activity a) { stages.put(a, s); }
    public Stage getLifecycleStageOf(Activity a) { return stages.get(a); }
    public void addLifecycleCallback(ActivityLifecycleCallback c) { }
    public void removeLifecycleCallback(ActivityLifecycleCallback c) { }
}
