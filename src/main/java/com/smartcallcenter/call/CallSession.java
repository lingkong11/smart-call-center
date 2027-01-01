package com.smartcallcenter.call;

import com.smartcallcenter.media.AudioSink;
import com.smartcallcenter.media.PlaybackQueue;

import com.smartcallcenter.ai.voice.AsrClient;
import com.smartcallcenter.media.BargeInVad;
import com.smartcallcenter.common.Cancellation;
import com.smartcallcenter.ai.core.ConversationEngine;
import com.smartcallcenter.ai.core.InsightAnalyzer;
import com.smartcallcenter.ai.core.LlmClient;
import com.smartcallcenter.ai.channel.VoiceChannelAdapter;
import com.smartcallcenter.ai.voice.OfflineAsrClient;
import com.smartcallcenter.ai.core.OfflineLlmClient;
import com.smartcallcenter.ai.voice.OfflineTtsClient;
import com.smartcallcenter.ai.tool.ToolRegistry;
import com.smartcallcenter.ai.voice.TtsClient;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.integration.TraceContext;
import com.smartcallcenter.security.TenantContext;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** One authoritative state machine per call. Owns playback, VAD, AI pipeline and message context. */
public class CallSession {

    private static final Logger log = LoggerFactory.getLogger(CallSession.class);

    private final String callId;
    private final String traceId = TraceContext.current();
    private final CallRecord record;
    private final SessionRegistry registry;
    private final CallcenterProperties properties;
    private final EslGateway esl;
    private final PlaybackQueue playbackQueue;
    private final BargeInVad vad;
    private final List<LlmClient.Message> context = new ArrayList<>();
    private final AtomicInteger turnSeq = new AtomicInteger();
    private final AtomicBoolean ended = new AtomicBoolean(false);
    private final AtomicBoolean drainStarted = new AtomicBoolean(false);
    private final AtomicBoolean speechGenerating = new AtomicBoolean(false);

    private volatile CallState state = CallState.CREATED;
    private volatile AudioSink sink;
    private volatile AsrClient.Session asrSession;
    private volatile String bridgeLegUuid;
    private volatile Cancellation generation = new Cancellation();
    private volatile long lastActivityMs = System.currentTimeMillis();
    private volatile long utteranceStartMs = lastActivityMs;

    public CallSession(CallRecord record, SessionRegistry registry, EslGateway esl) {
        this.record = record;
        this.callId = record.getId();
        this.registry = registry;
        this.properties = registry.properties();
        this.esl = esl;
        this.playbackQueue = new PlaybackQueue(properties.getAudio().getMaxQueueFrames());
        this.vad = new BargeInVad(properties.getVad().getRmsThreshold(),
                properties.getVad().getSpeechStartMs(), properties.getVad().getTailSilenceMs());
        if (record.getTransferCount() == null) {
            record.setTransferCount(0);
        }
        this.context.add(new LlmClient.Message("system",
                record.getInstructions() == null ? properties.getInstructions() : record.getInstructions()));
    }

    public String getCallId() { return callId; }
    public CallRecord getRecord() { return record; }
    public CallState getState() { return state; }
    public boolean isEnded() { return ended.get(); }
    public long getLastActivityMs() { return lastActivityMs; }
    public int queuedFrames() { return playbackQueue.size(); }
    public long droppedFrames() { return playbackQueue.droppedFrames(); }
    public String getBridgeLegUuid() { return bridgeLegUuid; }

    public void onChannelCreate(String callerNumber, String calleeNumber) {
        record.setCallerNumber(callerNumber);
        record.setCalleeNumber(calleeNumber);
        record.setState(state.name());
        record.setStatus("ACTIVE");
        record.setStartedAt(LocalDateTime.now());
        registry.store().createCall(record);
        publish("CHANNEL_CREATE", "caller=" + callerNumber + ", callee=" + calleeNumber);
    }

    public void onChannelAnswer() {
        lastActivityMs = System.currentTimeMillis();
        transition(CallState.GREETING, "CHANNEL_ANSWER");
        record.setAnsweredAt(LocalDateTime.now());
        registry.store().updateCall(record);
        registry.executor().submit(this::attachAudioFork);
    }

    private void attachAudioFork() {
        try {
            String wsUrl = properties.getAudio().getWsBaseUrl() + "/" + callId;
            boolean binary = "binary".equalsIgnoreCase(properties.getAudio().getProtocol());
            esl.audioForkStart(callId, wsUrl, callId, binary, properties.getAudio().getSampleRate());
            log.info("audio_fork started for call {} (binary={})", callId, binary);
        } catch (Exception e) {
            log.error("Failed to start audio_fork for call {}", callId, e);
            publish("AUDIO_FORK_ERROR", e.getMessage());
        }
    }

    /** Called by /audio/{callId} once FreeSWITCH opens its WebSocket. */
    public void onAudioConnected(AudioSink sink) {
        this.sink = sink;
        lastActivityMs = System.currentTimeMillis();
        speechGenerating.set(true);
        transition(CallState.SPEAKING, "AUDIO_CONNECTED");
        Cancellation token = generation;
        registry.executor().submit(() -> {
            try {
                speak(record.getGreeting() == null ? properties.getGreeting() : record.getGreeting(), token);
            } catch (Exception e) {
                publish("AI_ERROR", e.getMessage());
                speakFallback(token);
            } finally {
                speechGenerating.set(false);
            }
        });
        startDrain();
    }

    public void onAudioDisconnected() {
        this.sink = null;
        publish("AUDIO_DISCONNECTED", null);
    }

    /** Called for every 20 ms s16le mono PCM frame received from FreeSWITCH. */
    public void onPcmFrame(byte[] frame) {
        onPcmFrame(frame, System.currentTimeMillis());
    }

    /** Frame entry with an explicit clock, primarily for deterministic tests. */
    public void onPcmFrame(byte[] frame, long nowMs) {
        if (ended.get() || frame == null || frame.length == 0) {
            return;
        }
        lastActivityMs = nowMs;
        AsrClient.Session activeAsr = asrSession;
        if (activeAsr != null && !generation.isCancelled()) {
            activeAsr.accept(frame);
        }
        BargeInVad.Event event = vad.onFrame(frame, nowMs);
        if (event == BargeInVad.Event.SPEECH_START && state == CallState.SPEAKING
                && properties.getVad().isBargeInEnabled()) {
            interrupt("vad");
        } else if (event == BargeInVad.Event.SPEECH_END && !ended.get()) {
            utteranceStartMs = nowMs;
            AsrClient.Session current = asrSession;
            if (current != null) {
                current.finish();
            } else {
                onUtteranceFinal("", generation);
            }
        }
    }

    /** Zero-tail interruption: cancel generation, clear queue, killAudio on WS, clear FS playout buffer. */
    public void interrupt(String reason) {
        generation.cancel();
        closeAsr();
        playbackQueue.clear();
        speechGenerating.set(false);
        AudioSink current = sink;
        if (current != null) {
            current.killAudio();
        }
        try {
            esl.audioForkStopPlay(callId);
        } catch (Exception e) {
            log.debug("stop_play not supported or failed for {}: {}", callId, e.getMessage());
        }
        appendTurn("system", "播报被打断（" + reason + "）", true, "INTERRUPTED");
        publish("BARGE_IN", reason);
        generation = new Cancellation();
        openAsr();
        transition(CallState.LISTENING, "LISTENING");
    }

    public void onDtmf(String digit) {
        lastActivityMs = System.currentTimeMillis();
        publish("DTMF", digit);
        if (digit != null && digit.equals(properties.getCall().getDtmfTransferDigit())) {
            appendTurn("system", "DTMF 转人工请求：" + digit, false, null);
            onTransferRequested();
        }
    }

    protected void onTransferRequested() {
        transferToAgent(properties.getCall().getAgentExtension());
    }

    /** Transfers the A-leg to an agent B-leg while keeping the A-leg alive for fallback. */
    public TransferStrategy.TransferResult transferToAgent(String agentExtension) {
        if (ended.get() || state == CallState.TRANSFERRING || registry.transferStrategy() == null
                || record.getTransferCount() >= 3) {
            publish("TRANSFER_LIMIT", null);
            return null;
        }
        generation.cancel();
        closeAsr();
        playbackQueue.clear();
        speechGenerating.set(false);
        // Keep the A-leg audio_fork alive until the B-leg actually answers:
        // stopping the fork early removes FreeSWITCH's media bug, which ends the
        // dialplan silence_stream and hangs up the A-leg when originate fails.
        transition(CallState.TRANSFERRING, "TRANSFER_STARTED");
        TransferStrategy.TransferResult result;
        try {
            result = registry.transferStrategy().transfer(this, agentExtension);
        } catch (Exception e) {
            publish("TRANSFER_FAILED", e.getMessage());
            appendTurn("system", "坐席暂不可达，已返回 AI 会话", false, "FAILED");
            generation = new Cancellation();
            openAsr();
            transition(CallState.LISTENING, "TRANSFER_BACK");
            return null;
        }
        if (result != null) {
            this.bridgeLegUuid = result.bLegUuid();
            appendTurn("system", "转接人工坐席：" + agentExtension, false, "TRANSFERRING");
        }
        return result;
    }

    /** Called when the agent B-leg answers; bridges it to the waiting A-leg. */
    public void onAgentAnswered(String bLegUuid) {
        if (bLegUuid == null || !bLegUuid.equals(bridgeLegUuid) || ended.get()) {
            return;
        }
        try {
            esl.audioForkStop(callId);
        } catch (Exception e) {
            log.debug("audio_fork stop skipped before bridge for {}: {}", callId, e.getMessage());
        }
        try {
            esl.bridge(callId, bLegUuid);
            publish("AGENT_BRIDGED", bLegUuid);
        } catch (Exception e) {
            publish("BRIDGE_ERROR", e.getMessage());
            onAgentHangup(bLegUuid);
        }
    }

    /** Called when the agent B-leg hangs up; restores AI media and context on the surviving A-leg. */
    public void onAgentHangup(String bLegUuid) {
        if (bLegUuid == null || !bLegUuid.equals(bridgeLegUuid) || ended.get()
                || state != CallState.TRANSFERRING) {
            return;
        }
        bridgeLegUuid = null;
        int transfers = record.getTransferCount() == null ? 0 : record.getTransferCount();
        record.setTransferCount(transfers + 1);
        appendTurn("system", "坐席已挂断，返回 AI 会话", false, "TRANSFER_BACK");
        generation = new Cancellation();
        openAsr();
        transition(CallState.LISTENING, "TRANSFER_BACK");
        attachAudioFork();
    }

    public void onForkEvent(String eventName, String body) {
        log.info("fork event {} for {}: {}", eventName, callId, body);
        publish("FORK_" + eventName.toUpperCase(), body);
        if ("connect_failed".equals(eventName)) {
            appendTurn("system", "音频通道连接失败", false, "FAILED");
        }
    }

    public void onSilenceTimeout() {
        appendTurn("system", properties.getFallbackText(), false, "TIMEOUT");
        publish("SILENCE_TIMEOUT", null);
        onHangup("SILENCE_TIMEOUT");
    }

    public void onHangup(String reason) {
        if (!ended.compareAndSet(false, true)) {
            return;
        }
        generation.cancel();
        closeAsr();
        bridgeLegUuid = null;
        state = CallState.ENDED;
        vad.reset();
        playbackQueue.clear();
        speechGenerating.set(false);
        record.setState(state.name());
        record.setStatus("COMPLETED");
        record.setEndedAt(LocalDateTime.now());
        record.setEndReason(reason == null ? "HANGUP" : reason);
        registry.store().updateCall(record);
        AudioSink current = sink;
        sink = null;
        if (current != null) {
            current.killAudio();
        }
        try {
            esl.audioForkStop(callId);
        } catch (Exception e) {
            log.debug("audio_fork stop skipped for {}: {}", callId, e.getMessage());
        }
        publish("ENDED", record.getEndReason());
        finalizePostCall();
        registry.remove(callId);
    }

    private void finalizePostCall() {
        try {
            List<Turn> turns = registry.store().listTurns(callId);
            if (registry.metrics() != null) {
                int ragHits = (int) turns.stream()
                        .filter(t -> Boolean.TRUE.equals(t.getRagHit())).count();
                registry.metrics().summarize(record, turns, traceId, ragHits);
            }
            if (registry.insightAnalyzer() != null) {
                List<InsightAnalyzer.TurnView> views = turns.stream()
                        .map(t -> new InsightAnalyzer.TurnView(t.getRole(), t.getText(),
                                t.getIntent(), Boolean.TRUE.equals(t.getDegraded())))
                        .toList();
                registry.insightAnalyzer().submitAsync(callId, views, traceId,
                        task -> TenantContext.wrap(TraceContext.wrap(task)));
            }
        } catch (Exception e) {
            log.warn("Post-call summary or analysis failed for {}: {}", callId, e.getMessage());
        }
    }

    public void appendTurn(String role, String text, boolean bargeIn, String playbackStatus) {
        recordTurn(newTurn(role, text, bargeIn, playbackStatus));
    }

    private void onUtteranceFinal(String text, Cancellation token) {
        if (token.isCancelled() || ended.get()) {
            return;
        }
        if (text == null || text.isBlank()) {
            publish("ASR_EMPTY", null);
            return;
        }
        int asrMs = (int) Math.max(0, System.currentTimeMillis() - utteranceStartMs);
        transition(CallState.THINKING, "THINKING");
        Turn userTurn = newTurn("user", text, false, null);
        userTurn.setAsrMs(asrMs);
        recordTurn(userTurn);

        if (registry.conversation() != null) {
            respondThroughKernel(text, asrMs, token);
            return;
        }

        List<LlmClient.Message> messages = new ArrayList<>(context);
        messages.add(new LlmClient.Message("user", text));
        try {
            long llmStart = System.currentTimeMillis();
            LlmClient.Reply reply = llm().complete(messages, ToolRegistry.QUERY_ORDER_ONLY, token);
            if (reply.toolName() != null && registry.tools() != null) {
                String toolResult = registry.tools().invoke(reply.toolName(), reply.toolArgs());
                Turn toolTurn = newTurn("tool", toolResult, false, null);
                toolTurn.setToolName(reply.toolName());
                toolTurn.setToolResultJson(toolResult);
                recordTurn(toolTurn);
                messages.add(new LlmClient.Message("assistant", ""));
                messages.add(new LlmClient.Message("tool", toolResult));
                reply = llm().complete(messages, Map.of(), token);
            }
            int llmMs = (int) (System.currentTimeMillis() - llmStart);
            if (reply.text() != null && reply.text().contains("[TRANSFER]")) {
                appendTurn("system", reply.text(), false, "TRANSFER");
                context.add(new LlmClient.Message("assistant", reply.text()));
                onTransferRequested();
                return;
            }
            long ttsStart = System.currentTimeMillis();
            speak(reply.text() == null ? "" : reply.text(), token);
            int ttsMs = (int) (System.currentTimeMillis() - ttsStart);
            Turn assistant = newTurn("assistant", reply.text(), false, "PLAYED");
            assistant.setAsrMs(asrMs);
            assistant.setLlmMs(llmMs);
            assistant.setTtsMs(ttsMs);
            recordTurn(assistant);
            context.add(new LlmClient.Message("user", text));
            context.add(new LlmClient.Message("assistant", reply.text()));
            if (context.size() > 20) {
                context.subList(1, context.size() - 20).clear();
            }
        } catch (Exception e) {
            if (!token.isCancelled()) {
                publish("AI_ERROR", e.getMessage());
                speakFallback(token);
            }
        }
    }

    private void respondThroughKernel(String text, int asrMs, Cancellation token) {
        try {
            ConversationEngine.TurnResult result = registry.conversation().respond(
                    VoiceChannelAdapter.toTurnRequest(callId, text, traceId,
                            properties.getFallbackText(), token, ToolRegistry.QUERY_ORDER_ONLY));
            long ttsStart = System.currentTimeMillis();
            speak(result.text() == null ? "" : result.text(), token);
            int ttsMs = (int) (System.currentTimeMillis() - ttsStart);
            Turn assistant = newTurn("assistant", result.text(), false, "PLAYED");
            assistant.setAsrMs(asrMs);
            assistant.setFirstTokenMs((int) Math.min(Integer.MAX_VALUE, Math.max(0L, result.latencyMs())));
            assistant.setRetrievalMs((int) Math.min(Integer.MAX_VALUE, Math.max(0L, result.retrievalMs())));
            assistant.setRagHit(!result.ragChunkIds().isEmpty());
            assistant.setRagChunkIds(registry.objectMapper().writeValueAsString(result.ragChunkIds()));
            assistant.setIntent(result.intent());
            assistant.setSlotsJson(registry.objectMapper().writeValueAsString(result.slots()));
            assistant.setStage(result.stage());
            assistant.setDegraded(result.degraded());
            assistant.setDegradeReason(result.degradeReason());
            assistant.setTraceId(result.traceId());
            assistant.setTtsMs(ttsMs);
            recordTurn(assistant);
            context.add(new LlmClient.Message("user", text));
            context.add(new LlmClient.Message("assistant", result.text()));
            if (context.size() > 20) {
                context.subList(1, context.size() - 20).clear();
            }
        } catch (Exception e) {
            if (!token.isCancelled()) {
                publish("AI_ERROR", e.getMessage());
                speakFallback(token);
            }
        }
    }

    private void speak(String text, Cancellation token) {
        transition(CallState.SPEAKING, "SPEAKING");
        speechGenerating.set(true);
        try {
            tts().synthesize(text, record.getVoice(), frame -> {
                if (!token.isCancelled() && !ended.get()) {
                    playbackQueue.offer(frame);
                }
            }, token);
        } finally {
            speechGenerating.set(false);
        }
    }

    private void speakFallback(Cancellation token) {
        try {
            speak(properties.getFallbackText(), token);
            appendTurn("system", properties.getFallbackText(), false, "FALLBACK");
        } catch (Exception e) {
            publish("FALLBACK_ERROR", e.getMessage());
        }
    }

    private void enterListening() {
        if (ended.get() || state == CallState.LISTENING || state == CallState.TRANSFERRING) {
            return;
        }
        generation = new Cancellation();
        openAsr();
        transition(CallState.LISTENING, "LISTENING");
    }

    private void openAsr() {
        closeAsr();
        Cancellation token = generation;
        try {
            asrSession = asr().open(
                    partial -> publish("ASR_PARTIAL", partial),
                    finalText -> onUtteranceFinal(finalText, token),
                    error -> publish("ASR_ERROR", error.getMessage()));
        } catch (Exception e) {
            publish("ASR_ERROR", e.getMessage());
        }
    }

    private void closeAsr() {
        AsrClient.Session current = asrSession;
        asrSession = null;
        if (current != null) {
            current.close();
        }
    }

    private AsrClient asr() {
        return registry.ai() == null ? new OfflineAsrClient() : registry.ai().asr();
    }

    private LlmClient llm() {
        return registry.ai() == null ? new OfflineLlmClient() : registry.ai().llm();
    }

    private TtsClient tts() {
        return registry.ai() == null ? new OfflineTtsClient() : registry.ai().tts();
    }

    private void transition(CallState next, String event) {
        state = next;
        record.setState(next.name());
        registry.store().updateCall(record);
        publish(event, null);
    }

    private Turn newTurn(String role, String text, boolean bargeIn, String playbackStatus) {
        Turn turn = new Turn();
        turn.setCallId(callId);
        turn.setSeq(turnSeq.incrementAndGet());
        turn.setRole(role);
        turn.setText(text);
        turn.setBargeIn(bargeIn);
        turn.setPlaybackStatus(playbackStatus);
        turn.setTraceId(traceId);
        return turn;
    }

    private void recordTurn(Turn turn) {
        registry.store().appendTurn(turn);
        publish("TURN", turn.getText());
    }

    private void startDrain() {
        if (!drainStarted.compareAndSet(false, true)) {
            return;
        }
        registry.executor().submit(() -> {
            while (!ended.get()) {
                AudioSink current = sink;
                if (current == null || !current.isOpen()) {
                    sleep20();
                    continue;
                }
                byte[] frame = playbackQueue.poll();
                if (frame == null) {
                    if (state == CallState.SPEAKING && !speechGenerating.get() && !generation.isCancelled()) {
                        enterListening();
                    }
                    sleep20();
                    continue;
                }
                try {
                    current.sendPcm(frame);
                } catch (Exception e) {
                    log.warn("Failed to send PCM frame for {}: {}", callId, e.getMessage());
                    break;
                }
            }
        });
    }

    private static void sleep20() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void publish(String type, String text) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("callId", callId);
        event.put("state", state.name());
        event.put("timestamp", System.currentTimeMillis());
        if (text != null) {
            event.put("text", text);
        }
        registry.publish(callId, event);
    }

    /** Generates a 440 Hz sine tone as 20 ms s16le mono PCM frames. */
    public static byte[][] generateTone(int sampleRate, int frameBytes, int frames) {
        int samplesPerFrame = frameBytes / 2;
        byte[][] result = new byte[frames][frameBytes];
        for (int f = 0; f < frames; f++) {
            for (int i = 0; i < samplesPerFrame; i++) {
                int n = f * samplesPerFrame + i;
                double envelope = Math.min(1.0, n / 800.0) * Math.min(1.0, (frames * samplesPerFrame - n) / 800.0);
                short value = (short) (Math.sin(2 * Math.PI * 440 * n / sampleRate) * 6000 * envelope);
                result[f][i * 2] = (byte) (value & 0xFF);
                result[f][i * 2 + 1] = (byte) ((value >> 8) & 0xFF);
            }
        }
        return result;
    }
}
