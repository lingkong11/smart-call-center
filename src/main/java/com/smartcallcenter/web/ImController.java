package com.smartcallcenter.web;

import com.smartcallcenter.ai.channel.ImChannelAdapter;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/im")
public class ImController {

    private final ImChannelAdapter adapter;

    public ImController(ImChannelAdapter adapter) {
        this.adapter = adapter;
    }

    public record ChatRequest(String sessionId, String message) {
    }

    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody ChatRequest request) {
        String answer = adapter.reply(request.sessionId(), request.message());
        return Map.of("sessionId", request.sessionId() == null ? "" : request.sessionId(),
                "reply", answer);
    }
}
