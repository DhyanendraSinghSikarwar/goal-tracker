package androidx.test.internal.runner.intent;

import android.content.Intent;
import androidx.test.runner.intent.IntentMonitor;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class IntentMonitorImpl implements IntentMonitor { public void signalIntent(Intent i) { } }
