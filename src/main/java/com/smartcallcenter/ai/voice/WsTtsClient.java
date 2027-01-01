package com.smartcallcenter.ai.voice;

import com.smartcallcenter.common.Cancellation;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Configurable streaming TTS adapter over WebSocket emitting 20 ms PCM frames. */
public class WsTtsClient implements TtsClient {

    private final String uri;
    private final String token;
    private final ObjectMapper objectMapper;

    public WsTtsClient(String uri, String token) {
        this(uri, token, new ObjectMapper());
    }

    public WsTtsClient(String uri, String token, ObjectMapper objectMapper) {
        this.uri = uri;
        this.token = token == null ? "" : token;
        this.objectMapper = objectMapper;
    }

    @Override
    public void synthesize(String text, String voice, Consumer<byte[]> onFrame, Cancellation cancellation) {
        CountDownLatch done = new CountDownLatch(1);
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (!token.isEmpty()) {
            headers.add("Authorization", "Bearer " + token);
        }
        try {
            WebSocketSession socket = new StandardWebSocketClient()
                    .execute(new Handler(onFrame, done), headers, URI.create(uri))
                    .get();
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("type", "synthesize");
            request.put("text", text == null ? "" : text);
            request.put("voice", voice == null ? "default" : voice);
            socket.sendMessage(new TextMessage(objectMapper.writeValueAsString(request)));
            long deadline = System.currentTimeMillis() + 10_000L;
            while (done.getCount() > 0 && System.currentTimeMillis() < deadline) {
                if (cancellation.isCancelled()) {
                    break;
                }
                done.await(100, TimeUnit.MILLISECONDS);
            }
            if (socket.isOpen()) {
                socket.close();
            }
            cancellation.throwIfCancelled();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("TTS WebSocket failed: " + e.getMessage(), e);
        }
    }

    private class Handler extends AbstractWebSocketHandler {
        private final Consumer<byte[]> onFrame;
        private final CountDownLatch done;

        Handler(Consumer<byte[]> onFrame, CountDownLatch done) {
            this.onFrame = onFrame;
            this.done = done;
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            try {
                JsonNode node = objectMapper.readTree(message.getPayload());
                String audio = firstText(node, "audio", "data", "pcm");
                if (!audio.isEmpty()) {
                    onFrame.accept(Base64.getDecoder().decode(audio));
                }
                if (node.path("done").asBoolean(false) || "done".equals(node.path("type").asText(""))) {
                    done.countDown();
                }
            } catch (Exception e) {
                done.countDown();
                throw new IllegalStateException("Invalid TTS frame: " + e.getMessage(), e);
            }
        }

        @Override
        public void handleTransportError(WebSocketSession session, Throwable exception) {
            done.countDown();
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            done.countDown();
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
