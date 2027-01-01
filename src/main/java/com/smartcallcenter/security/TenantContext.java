package com.smartcallcenter.security;

/** Thread-bound tenant identity; the persistence layer reads this value for every business SQL. */
public final class TenantContext {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();
    private static volatile long defaultTenantId = 1L;

    private TenantContext() {
    }

    public static void setDefaultTenantId(long tenantId) {
        defaultTenantId = tenantId;
    }

    public static void set(long tenantId) {
        CURRENT.set(tenantId);
    }

    public static long get() {
        Long value = CURRENT.get();
        return value == null ? defaultTenantId : value;
    }

    public static boolean isExplicit() {
        return CURRENT.get() != null;
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Propagates the calling thread's tenant identity into an asynchronous task. */
    public static Runnable wrap(Runnable task) {
        Long captured = CURRENT.get();
        return () -> {
            Long previous = CURRENT.get();
            try {
                if (captured != null) {
                    CURRENT.set(captured);
                }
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
