package androidx.test.platform.app;

import android.app.Instrumentation;
import android.os.Bundle;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class InstrumentationRegistry {
    private static Instrumentation it;
    public static void registerInstance(Instrumentation i, Bundle b) { it = i; }
    public static Instrumentation getInstrumentation() { return it; }
}
