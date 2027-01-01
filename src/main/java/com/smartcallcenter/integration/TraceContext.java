package com.smartcallcenter.integration;

/** Thread-bound trace identifier shared by turns, metrics and third-party logs. */
public final class TraceContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TraceContext() {
    }

    public static String current() {
        String value = CURRENT.get();
        if (value == null || value.isBlank()) {
            value = java.util.UUID.randomUUID().toString().replace("-", "");
            CURRENT.set(value);
        }
        return value;
    }

    public static void set(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            CURRENT.remove();
        } else {
            CURRENT.set(traceId);
        }
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static Runnable wrap(Runnable task) {
        String captured = current();
        return () -> {
            String previous = CURRENT.get();
            try {
                CURRENT.set(captured);
                task.run();
            } finally {
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
        };
    }
}
