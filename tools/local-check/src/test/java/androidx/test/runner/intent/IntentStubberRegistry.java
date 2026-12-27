package androidx.test.runner.intent;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public final class IntentStubberRegistry {
    public static boolean isLoaded() { return false; }
    public static IntentStubber getInstance() { return null; }
}
