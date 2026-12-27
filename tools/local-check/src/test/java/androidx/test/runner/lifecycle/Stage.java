package androidx.test.runner.lifecycle;

/** Stand-in for a test helper from Google's servers. Only what Robolectric calls. */
public enum Stage { PRE_ON_CREATE, CREATED, STARTED, RESUMED, PAUSED, STOPPED, RESTARTED, DESTROYED }
