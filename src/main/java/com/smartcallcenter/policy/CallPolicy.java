package com.smartcallcenter.policy;

/** Pre-call policy hook; whitelist, time-window, frequency and DNC implementations plug in here. */
public interface CallPolicy {

    Decision evaluate(String callee);

    record Decision(boolean allowed, String reason) {
        public static Decision allow() {
            return new Decision(true, null);
        }

        public static Decision deny(String reason) {
            return new Decision(false, reason);
        }
    }
}
