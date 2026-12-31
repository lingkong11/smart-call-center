package com.smartcallcenter.config;

import com.smartcallcenter.store.service.CallRecordService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Applies app_config values to the live CallcenterProperties on startup and on every save. */
@Service
public class ConfigService implements ApplicationRunner {

    private final CallRecordService store;
    private final CallcenterProperties properties;

    public ConfigService(CallRecordService store, CallcenterProperties properties) {
        this.store = store;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        reload();
    }

    public void reload() {
        Map<String, String> config = store.getConfig(false);
        apply(config.get("greeting"), properties::setGreeting);
        apply(config.get("instructions"), properties::setInstructions);
        apply(config.get("fallback_text"), properties::setFallbackText);
        applyInt(config.get("vad_rms_threshold"), properties.getVad()::setRmsThreshold);
        applyInt(config.get("vad_speech_start_ms"), properties.getVad()::setSpeechStartMs);
        applyInt(config.get("vad_tail_silence_ms"), properties.getVad()::setTailSilenceMs);
        applyBool(config.get("vad_barge_in_enabled"), properties.getVad()::setBargeInEnabled);
        apply(config.get("ai_extension"), properties.getCall()::setAiExtension);
        apply(config.get("agent_extension"), properties.getCall()::setAgentExtension);
        apply(config.get("transfer_digit"), properties.getCall()::setDtmfTransferDigit);
    }

    public void save(Map<String, String> updates) {
        store.saveConfig(updates);
        reload();
    }

    /** Effective model settings, including values inherited from environment variables. */
    public Map<String, String> modelSettings() {
        Map<String, String> config = store.getConfig(false);
        Map<String, String> result = new LinkedHashMap<>(config);
        result.putIfAbsent("llm_model", "qwen-plus");
        result.putIfAbsent("llm_base_url", System.getenv("LLM_BASE_URL"));
        result.putIfAbsent("llm_api_key", System.getenv("LLM_API_KEY"));
        result.putIfAbsent("asr_ws_url", System.getenv("ASR_WS_URL"));
        result.putIfAbsent("asr_token", System.getenv("ASR_TOKEN"));
        result.putIfAbsent("tts_ws_url", System.getenv("TTS_WS_URL"));
        result.putIfAbsent("tts_token", System.getenv("TTS_TOKEN"));
        result.putIfAbsent("tts_voice", System.getenv("TTS_VOICE"));
        result.replaceAll((key, value) -> value == null ? "" : value);
        return result;
    }

    private static void apply(String value, java.util.function.Consumer<String> setter) {
        if (value != null && !value.isBlank()) {
            setter.accept(value);
        }
    }

    private static void applyInt(String value, java.util.function.IntConsumer setter) {
        if (value != null && !value.isBlank()) {
            try {
                setter.accept(Integer.parseInt(value.trim()));
            } catch (NumberFormatException ignored) {
                // Keep the previous valid value when an operator enters malformed input.
            }
        }
    }

    private static void applyBool(String value, java.util.function.Consumer<Boolean> setter) {
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            setter.accept(Boolean.parseBoolean(value));
        }
    }
}
