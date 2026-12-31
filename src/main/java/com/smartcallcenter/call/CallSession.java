package com.smartcallcenter.call;

import com.smartcallcenter.ai.BargeInVad;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One authoritative state machine per call. Owns the playback queue, VAD and
 * message context in memory; FreeSWITCH remains a dumb media/call-control endpoint.
 */
public class CallSession {

    private static final Logger log = LoggerFactory.getLogger(CallSession.class);

    private final String callId;
    private final CallRecord record;
    private final SessionRegistry registry;
    private final CallcenterProperties properties;
    private final EslGateway esl;
    private final PlaybackQueue playbackQueue;
    private final BargeInVad vad;
    private final AtomicInteger turnSeq = new AtomicInteger();
    private final AtomicBoolean ended = new AtomicBoolean(false);
    private final AtomicBoolean drainStarted = new AtomicBoolean(false);

    private volatile CallState state = CallState.CREATED;
    private volatile AudioSink sink;
    private volatile long lastActivityMs = System.currentTimeMillis();

    public CallSession(CallRecord record, SessionRegistry registry, EslGateway esl) {
        this.record = record;
        this.callId = record.getId();
        this.registry = registry;
        this.properties = registry.properties();
        this.esl = esl;
        this.playbackQueue = new PlaybackQueue(properties.getAudio().getMaxQueueFrames());
        this.vad = new BargeInVad(properties.getVad().getRmsThreshold(),
                properties.getVad().getSpeechStartMs(), properties.getVad().getTailSilenceMs());
    }

    public String getCallId() { return callId; }
    public CallRecord getRecord() { return record; }
    public CallState getState() { return state; }
    public boolean isEnded() { return ended.get(); }
    public long getLastActivityMs() { return lastActivityMs; }
    public int queuedFrames() { return playbackQueue.size(); }
    public long droppedFrames() { return playbackQueue.droppedFrames(); }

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
        state = CallState.GREETING;
        record.setState(state.name());
        record.setAnsweredAt(LocalDateTime.now());
        registry.store().updateCall(record);
        publish("CHANNEL_ANSWER", null);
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
        state = CallState.SPEAKING;
        record.setState(state.name());
        registry.store().updateCall(record);
        // P0 verification: play a short tone and echo caller PCM back so the
        // bidirectional audio path and barge-in can be validated without models.
        for (byte[] frame : generateTone(properties.getAudio().getSampleRate(),
                properties.getAudio().getFrameBytes(), 20)) {
            playbackQueue.offer(frame);
        }
        startDrain();
        publish("AUDIO_CONNECTED", null);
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
        BargeInVad.Event event = vad.onFrame(frame, nowMs);
        if (event == BargeInVad.Event.SPEECH_START && state == CallState.SPEAKING
                && properties.getVad().isBargeInEnabled()) {
            interrupt("vad");
        } else if (event == BargeInVad.Event.SPEECH_END) {
            state = CallState.LISTENING;
            record.setState(state.name());
            registry.store().updateCall(record);
        }
        // P0 loopback echo: keeps the media path observable end to end.
        playbackQueue.offer(frame);
    }

    /** Zero-tail interruption: clear Java queue, killAudio on WS, clear FS playout buffer. */
    public void interrupt(String reason) {
        playbackQueue.clear();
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
    }

    public void onDtmf(String digit) {
        lastActivityMs = System.currentTimeMillis();
        publish("DTMF", digit);
        if (digit != null && digit.equals(properties.getCall().getDtmfTransferDigit())) {
            appendTurn("system", "DTMF 转人工请求：" + digit, false, null);
            // P3: originate agent B-leg and uuid_bridge while keeping A-leg alive.
        }
    }

    public void onForkEvent(String eventName, String body) {
        log.info("fork event {} for {}: {}", eventName, callId, body);
        publish("FORK_" + eventName.toUpperCase(), body);
        if ("connect_failed".equals(eventName)) {
            // P4: play locally synthesized fallback prompt and record it.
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
        state = CallState.ENDED;
        vad.reset();
        playbackQueue.clear();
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
        registry.remove(callId);
    }

    public void appendTurn(String role, String text, boolean bargeIn, String playbackStatus) {
        Turn turn = new Turn();
        turn.setCallId(callId);
        turn.setSeq(turnSeq.incrementAndGet());
        turn.setRole(role);
        turn.setText(text);
        turn.setBargeIn(bargeIn);
        turn.setPlaybackStatus(playbackStatus);
        registry.store().appendTurn(turn);
        publish("TURN", text);
    }

    private void startDrain() {
        if (!drainStarted.compareAndSet(false, true)) {
            return;
        }
        registry.executor().submit(() -> {
            while (!ended.get()) {
                AudioSink current = sink;
                if (current == null || !current.isOpen()) {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                byte[] frame = playbackQueue.poll();
                if (frame == null) {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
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
