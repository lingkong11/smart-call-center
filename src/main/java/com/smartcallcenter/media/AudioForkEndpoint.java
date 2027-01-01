package com.smartcallcenter.media;

import com.smartcallcenter.media.AudioSink;
import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;

/**
 * Single WebSocket endpoint for all calls. FreeSWITCH sends 8 kHz s16le mono
 * binary frames upstream; Java writes PCM back either as binary frames
 * (hoyinli26 fork) or base64 JSON {@code streamAudio} (stock drachtio fork).
 */
@Component
@ServerEndpoint(value = "/audio/{callId}", configurator = AudioForkEndpoint.SubprotocolConfigurator.class)
public class AudioForkEndpoint implements AudioSink {

    private static final Logger log = LoggerFactory.getLogger(AudioForkEndpoint.class);
    private static final String SUBPROTOCOL = "audio.drachtio.org";

    private static volatile SessionRegistry registry;

    private Session session;
    private CallSession callSession;
    private boolean binaryMode;
    private long receivedFrames;
    private long sentFrames;

    public static void bindRegistry(SessionRegistry registry) {
        AudioForkEndpoint.registry = registry;
    }

    @OnOpen
    public void onOpen(Session session, @PathParam("callId") String callId) {
        this.session = session;
        CallSession found = registry == null ? null : registry.get(callId);
        if (found == null) {
            log.warn("No active CallSession for audio socket {}", callId);
            closeQuietly();
            return;
        }
        this.callSession = found;
        this.binaryMode = "binary".equalsIgnoreCase(registry.properties().getAudio().getProtocol());
        found.onAudioConnected(this);
        log.info("Audio socket connected for call {} (binary={})", callId, binaryMode);
    }

    @OnMessage
    public void onBinary(byte[] pcm) {
        if (callSession != null) {
            if (++receivedFrames % 50 == 1) {
                log.debug("Audio WS received {} frames for call {}", receivedFrames, callSession.getCallId());
            }
            callSession.onPcmFrame(pcm);
        }
    }

    @OnMessage
    public void onText(String text) {
        // First text frame carries metadata ({"callId": "..."}); control replies are logged.
        log.debug("Audio control text: {}", text);
    }

    @OnClose
    public void onClose() {
        if (callSession != null) {
            callSession.onAudioDisconnected();
        }
    }

    @OnError
    public void onError(Throwable error) {
        log.warn("Audio socket error for call {}: {}", callSession != null ? callSession.getCallId() : "?",
                error.getMessage());
        onClose();
    }

    @Override
    public synchronized void sendPcm(byte[] frame) {
        if (!isOpen()) {
            return;
        }
        try {
            if (binaryMode) {
                session.getBasicRemote().sendBinary(ByteBuffer.wrap(frame));
            } else {
                int rate = registry.properties().getAudio().getSampleRate();
                String json = "{\"type\":\"streamAudio\",\"data\":{\"audioDataType\":\"raw\",\"sampleRate\":"
                        + rate + ",\"audioData\":\"" + Base64.getEncoder().encodeToString(frame) + "\"}}";
                session.getBasicRemote().sendText(json);
            }
            if (++sentFrames % 50 == 1 && callSession != null) {
                log.debug("Audio WS sent {} frames for call {}", sentFrames, callSession.getCallId());
            }
        } catch (IOException e) {
            log.warn("Failed to write PCM frame for call {}: {}",
                    callSession != null ? callSession.getCallId() : "?", e.getMessage());
        }
    }

    @Override
    public synchronized void sendText(String json) {
        if (!isOpen()) {
            return;
        }
        try {
            session.getBasicRemote().sendText(json);
        } catch (IOException e) {
            log.debug("Failed to write control text: {}", e.getMessage());
        }
    }

    @Override
    public void killAudio() {
        sendText("{\"type\":\"killAudio\"}");
    }

    @Override
    public boolean isOpen() {
        return session != null && session.isOpen();
    }

    private void closeQuietly() {
        if (session != null && session.isOpen()) {
            try {
                session.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }

    /** Negotiates the libwebsockets sub-protocol and creates one endpoint instance per call. */
    public static class SubprotocolConfigurator extends jakarta.websocket.server.ServerEndpointConfig.Configurator {
        @Override
        public String getNegotiatedSubprotocol(java.util.List<String> supported, java.util.List<String> requested) {
            return requested.contains(SUBPROTOCOL) ? SUBPROTOCOL : "";
        }

        @Override
        public <T> T getEndpointInstance(Class<T> endpointClass) {
            return endpointClass.cast(new AudioForkEndpoint());
        }
    }
}
