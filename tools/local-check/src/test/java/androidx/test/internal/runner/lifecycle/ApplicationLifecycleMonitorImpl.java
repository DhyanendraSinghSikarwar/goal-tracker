package androidx.test.internal.runner.lifecycle;

import android.app.Application;
import androidx.test.runner.lifecycle.*;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class ApplicationLifecycleMonitorImpl implements ApplicationLifecycleMonitor { public void signalLifecycleChange(Application a, ApplicationStage s) { } }
