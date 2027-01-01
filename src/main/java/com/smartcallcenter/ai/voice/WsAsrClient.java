package com.smartcallcenter.ai.voice;

import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.function.Consumer;

/** Configurable streaming ASR adapter over WebSocket with binary PCM upstream. */
public class WsAsrClient implements AsrClient {

    private final String uri;
    private final String token;
    private final ObjectMapper objectMapper;

    public WsAsrClient(String uri, String token) {
        this(uri, token, new ObjectMapper());
    }

    public WsAsrClient(String uri, String token, ObjectMapper objectMapper) {
        this.uri = uri;
        this.token = token == null ? "" : token;
        this.objectMapper = objectMapper;
    }

    @Override
    public Session open(Consumer<String> onPartial, Consumer<String> onFinal, Consumer<Throwable> onError) {
        try {
            WebSocketSession socket = new StandardWebSocketClient()
                    .execute(new Handler(onPartial, onFinal, onError), URI.create(uri).toString())
                    .get();
            return new Session() {
                @Override
                public void accept(byte[] pcm) {
                    try {
                        if (socket.isOpen()) {
                            socket.sendMessage(new BinaryMessage(pcm));
                        }
                    } catch (Exception e) {
                        onError.accept(e);
                    }
                }

                @Override
                public void finish() {
                    try {
                        if (socket.isOpen()) {
                            socket.sendMessage(new TextMessage("{\"type\":\"finish\"}"));
                        }
                    } catch (Exception e) {
                        onError.accept(e);
                    }
                }

                @Override
                public void close() {
                    try {
                        if (socket.isOpen()) {
                            socket.close();
                        }
                    } catch (Exception e) {
                        onError.accept(e);
                    }
                }
            };
        } catch (Exception e) {
            throw new IllegalStateException("ASR WebSocket connect failed: " + e.getMessage(), e);
        }
    }

    private class Handler extends AbstractWebSocketHandler {
        private final Consumer<String> onPartial;
        private final Consumer<String> onFinal;
        private final Consumer<Throwable> onError;

        Handler(Consumer<String> onPartial, Consumer<String> onFinal, Consumer<Throwable> onError) {
            this.onPartial = onPartial;
            this.onFinal = onFinal;
            this.onError = onError;
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            try {
                JsonNode node = objectMapper.readTree(message.getPayload());
                String text = firstText(node, "text", "result", "transcript");
                if (text.isEmpty()) {
                    return;
                }
                boolean finalChunk = node.path("is_final").asBoolean(false)
                        || node.path("final").asBoolean(false)
                        || "final".equals(node.path("type").asText(""));
                if (finalChunk || node.path("done").asBoolean(false)) {
                    onFinal.accept(text);
                } else {
                    onPartial.accept(text);
                }
            } catch (Exception e) {
                onError.accept(e);
            }
        }

        @Override
        public void handleTransportError(WebSocketSession session, Throwable exception) {
            onError.accept(exception);
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            if (!token.isEmpty() && status.getCode() != 1000) {
                onError.accept(new IllegalStateException("ASR socket closed: " + status));
            }
        }
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = node.path(field).asText("");
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }
}
