package androidx.test.runner.lifecycle;

import android.app.Activity;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public interface ActivityLifecycleCallback { void onActivityLifecycleChanged(Activity a, Stage s); }
