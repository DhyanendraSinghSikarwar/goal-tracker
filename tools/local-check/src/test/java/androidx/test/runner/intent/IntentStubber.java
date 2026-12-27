package androidx.test.runner.intent;

import android.app.Instrumentation;
import android.content.Intent;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public interface IntentStubber { Instrumentation.ActivityResult getActivityResultForIntent(Intent i); }
