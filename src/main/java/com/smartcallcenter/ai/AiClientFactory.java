package com.smartcallcenter.ai;

import com.smartcallcenter.ai.core.LlmClient;
import com.smartcallcenter.ai.core.OfflineLlmClient;
import com.smartcallcenter.ai.core.OpenAiLlmClient;
import com.smartcallcenter.ai.voice.AsrClient;
import com.smartcallcenter.ai.voice.OfflineAsrClient;
import com.smartcallcenter.ai.voice.OfflineTtsClient;
import com.smartcallcenter.ai.voice.TtsClient;
import com.smartcallcenter.ai.voice.WsAsrClient;
import com.smartcallcenter.ai.voice.WsTtsClient;

import com.smartcallcenter.config.ConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/** Selects online model adapters when configured, otherwise deterministic offline fallbacks. */
@Component
public class AiClientFactory {

    private final ConfigService config;
    private final ObjectMapper objectMapper;
    private final AsrClient offlineAsr = new OfflineAsrClient();
    private final LlmClient offlineLlm = new OfflineLlmClient();
    private final TtsClient offlineTts = new OfflineTtsClient();

    private volatile String fingerprint = "";
    private volatile AsrClient asr = offlineAsr;
    private volatile LlmClient llm = offlineLlm;
    private volatile TtsClient tts = offlineTts;

    public AiClientFactory(ConfigService config) {
        this(config, new ObjectMapper());
    }

    @Autowired
    public AiClientFactory(ConfigService config, ObjectMapper objectMapper) {
        this.config = config;
        this.objectMapper = objectMapper;
        refresh();
    }

    public synchronized void refresh() {
        Map<String, String> settings = config.modelSettings();
        String next = settings.toString();
        if (next.equals(fingerprint)) {
            return;
        }
        fingerprint = next;
        asr = has(settings, "asr_ws_url")
                ? new WsAsrClient(settings.get("asr_ws_url"), settings.get("asr_token"), objectMapper)
                : offlineAsr;
        llm = has(settings, "llm_base_url") && has(settings, "llm_api_key")
                ? new OpenAiLlmClient(settings.get("llm_base_url"), settings.get("llm_api_key"),
                        settings.get("llm_model"), objectMapper)
                : offlineLlm;
        tts = has(settings, "tts_ws_url")
                ? new WsTtsClient(settings.get("tts_ws_url"), settings.get("tts_token"), objectMapper)
                : offlineTts;
    }

    public AsrClient asr() {
        refresh();
        return asr;
    }

    public LlmClient llm() {
        refresh();
        return llm;
    }

    /** Stable bean for the AI kernel; resolves the active online/offline adapter on each call. */
    @Bean
    public LlmClient llmClient() {
        return (messages, tools, cancellation) -> llm().complete(messages, tools, cancellation);
    }

    public TtsClient tts() {
        refresh();
        return tts;
    }

    private static boolean has(Map<String, String> settings, String key) {
        String value = settings.get(key);
        return value != null && !value.isBlank();
    }
}
