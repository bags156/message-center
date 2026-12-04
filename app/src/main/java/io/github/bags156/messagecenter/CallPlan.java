package io.github.bags156.messagecenter;

/** What a Call button does: ring straight away, ask Android for leave to (once), or open the phone app. */
final class CallPlan {
    private CallPlan() {}

    static final int CALL = 0, ASK = 1, DIAL = 2;
    /** Set once Android has asked about placing calls, so a "no" isn't asked again on every tap. */
    static final String ASKED = "asked_call";

    static int choose(boolean allowed, boolean asked) {
        if (allowed) return CALL;
        return asked ? DIAL : ASK;
    }
}
