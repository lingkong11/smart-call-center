package com.smartcallcenter.call;

import java.util.Collection;

/** Contract for active in-memory session authority; implementations own the callId index. */
public interface SessionStore {

    CallSession get(String callId);

    Collection<CallSession> all();

    CallSession register(CallSession session);

    void remove(String callId);

    int activeCount();

    boolean isFull();
}
