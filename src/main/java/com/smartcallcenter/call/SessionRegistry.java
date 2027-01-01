package com.smartcallcenter.call;

import com.smartcallcenter.ai.AiClientFactory;
import com.smartcallcenter.ai.core.ConversationEngine;
import com.smartcallcenter.ai.core.InsightAnalyzer;
import com.smartcallcenter.ai.tool.ToolRegistry;
import com.smartcallcenter.metrics.CallMetricsService;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.store.service.CallRecordService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Authoritative in-memory registry of active CallSession objects, indexed by callId. */
@Component
public class SessionRegistry implements SessionStore {

    private static final Logger log = LoggerFactory.getLogger(SessionRegistry.class);

    private final Map<String, CallSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final ExecutorService executor;
    private final ObjectMapper objectMapper;
    private final CallcenterProperties properties;
    private final CallRecordService store;
    private final AiClientFactory ai;
    private final ToolRegistry tools;
    private volatile TransferStrategy transferStrategy;
    private volatile ConversationEngine conversation;
    private volatile CallMetricsService metrics;
    private volatile InsightAnalyzer insightAnalyzer;
    private final AtomicInteger threadIndex = new AtomicInteger();

    public SessionRegistry(ObjectMapper objectMapper, CallcenterProperties properties, CallRecordService store) {
        this(objectMapper, properties, store, null, null);
    }

    @Autowired
    public SessionRegistry(ObjectMapper objectMapper, CallcenterProperties properties, CallRecordService store,
                           AiClientFactory ai, ToolRegistry tools) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.store = store;
        this.ai = ai;
        this.tools = tools;
        this.executor = Executors.newFixedThreadPool(
                Math.max(4, properties.getCall().getMaxConcurrentCalls() * 2),
                r -> {
                    Thread t = new Thread(r, "call-worker-" + threadIndex.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
    }

    public ExecutorService executor() {
        return executor;
    }

    public CallcenterProperties properties() {
        return properties;
    }

    public CallRecordService store() {
        return store;
    }

    public ObjectMapper objectMapper() {
        return objectMapper;
    }

    public AiClientFactory ai() {
        return ai;
    }

    public ToolRegistry tools() {
        return tools;
    }

    @Autowired
    public void setTransferStrategy(TransferStrategy transferStrategy) {
        this.transferStrategy = transferStrategy;
    }

    public TransferStrategy transferStrategy() {
        return transferStrategy;
    }

    @Autowired(required = false)
    public void setConversationEngine(ConversationEngine conversation) {
        this.conversation = conversation;
    }

    public ConversationEngine conversation() {
        return conversation;
    }

    @Autowired(required = false)
    public void setCallMetricsService(CallMetricsService metrics) {
        this.metrics = metrics;
    }

    public CallMetricsService metrics() {
        return metrics;
    }

    @Autowired(required = false)
    public void setInsightAnalyzer(InsightAnalyzer insightAnalyzer) {
        this.insightAnalyzer = insightAnalyzer;
    }

    public InsightAnalyzer insightAnalyzer() {
        return insightAnalyzer;
    }

    public int activeCount() {
        return sessions.size();
    }

    @Scheduled(fixedDelayString = "${callcenter.call.sweep-interval-ms:5000}")
    public void sweepExpiredSessions() {
        sweepExpired(System.currentTimeMillis());
    }

    /** Ends sessions with no activity for silenceTimeoutSeconds; also catches missed hangup events. */
    public int sweepExpired(long nowMs) {
        long timeoutMs = Math.max(1L, properties.getCall().getSilenceTimeoutSeconds()) * 1000L;
        int ended = 0;
        for (CallSession session : sessions.values()) {
            if (!session.isEnded() && nowMs - session.getLastActivityMs() > timeoutMs) {
                session.onSilenceTimeout();
                ended++;
            }
        }
        return ended;
    }

    public boolean isFull() {
        return sessions.size() >= properties.getCall().getMaxConcurrentCalls();
    }

    public CallSession get(String callId) {
        return sessions.get(callId);
    }

    public Collection<CallSession> all() {
        return sessions.values();
    }

    public CallSession register(CallSession session) {
        if (isFull() && !sessions.containsKey(session.getCallId())) {
            throw new IllegalStateException("Max concurrent calls reached: " + properties.getCall().getMaxConcurrentCalls());
        }
        return sessions.putIfAbsent(session.getCallId(), session) == null ? session : sessions.get(session.getCallId());
    }

    public void remove(String callId) {
        sessions.remove(callId);
        List<SseEmitter> list = emitters.remove(callId);
        if (list != null) {
            for (SseEmitter emitter : list) {
                emitter.complete();
            }
        }
    }

    public SseEmitter subscribe(String callId) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(callId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> removeEmitter(callId, emitter));
        emitter.onTimeout(() -> removeEmitter(callId, emitter));
        emitter.onError(e -> removeEmitter(callId, emitter));
        return emitter;
    }

    private void removeEmitter(String callId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(callId);
        if (list != null) {
            list.remove(emitter);
        }
    }

    public void publish(String callId, Map<String, Object> event) {
        List<SseEmitter> list = emitters.get(callId);
        if (list == null || list.isEmpty()) {
            return;
        }
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            log.warn("Failed to serialize call event for {}", callId, e);
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name("call").data(payload));
            } catch (IOException | IllegalStateException e) {
                removeEmitter(callId, emitter);
            }
        }
    }
}
