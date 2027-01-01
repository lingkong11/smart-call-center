package com.smartcallcenter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "callcenter")
public class CallcenterProperties {

    private final Esl esl = new Esl();
    private final Audio audio = new Audio();
    private final Call call = new Call();
    private final Vad vad = new Vad();
    private String greeting = "您好，我是智能语音助手，请问有什么可以帮您？";
    private String instructions = "你是简洁专业的电话客服助手。";
    private String fallbackText = "抱歉，系统暂时繁忙，请稍后再试。";

    public Esl getEsl() { return esl; }
    public Audio getAudio() { return audio; }
    public Call getCall() { return call; }
    public Vad getVad() { return vad; }
    public String getGreeting() { return greeting; }
    public void setGreeting(String greeting) { this.greeting = greeting; }
    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }
    public String getFallbackText() { return fallbackText; }
    public void setFallbackText(String fallbackText) { this.fallbackText = fallbackText; }

    public static class Esl {
        private String host = "freeswitch";
        private int port = 8021;
        private String password = "ClueCon";
        private List<String> eventSubscriptions = new ArrayList<>();
        private int commandTimeoutSeconds = 10;
        private boolean enabled = true;

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public List<String> getEventSubscriptions() { return eventSubscriptions; }
        public void setEventSubscriptions(List<String> eventSubscriptions) { this.eventSubscriptions = eventSubscriptions; }
        public int getCommandTimeoutSeconds() { return commandTimeoutSeconds; }
        public void setCommandTimeoutSeconds(int commandTimeoutSeconds) { this.commandTimeoutSeconds = commandTimeoutSeconds; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class Audio {
        private String wsBaseUrl = "ws://app:8080/audio";
        /** json = drachtio classic (base64 text frames); binary = hoyinli26 binary direct stream. */
        private String protocol = "binary";
        private int sampleRate = 8000;
        private int frameBytes = 320;
        private int maxQueueFrames = 50;

        public String getWsBaseUrl() { return wsBaseUrl; }
        public void setWsBaseUrl(String wsBaseUrl) { this.wsBaseUrl = wsBaseUrl; }
        public String getProtocol() { return protocol; }
        public void setProtocol(String protocol) { this.protocol = protocol; }
        public int getSampleRate() { return sampleRate; }
        public void setSampleRate(int sampleRate) { this.sampleRate = sampleRate; }
        public int getFrameBytes() { return frameBytes; }
        public void setFrameBytes(int frameBytes) { this.frameBytes = frameBytes; }
        public int getMaxQueueFrames() { return maxQueueFrames; }
        public void setMaxQueueFrames(int maxQueueFrames) { this.maxQueueFrames = maxQueueFrames; }
    }

    public static class Call {
        private String aiExtension = "1000";
        private String agentExtension = "1002";
        private int maxConcurrentCalls = 10;
        private String dtmfTransferDigit = "9";
        private int silenceTimeoutSeconds = 30;

        public String getAiExtension() { return aiExtension; }
        public void setAiExtension(String aiExtension) { this.aiExtension = aiExtension; }
        public String getAgentExtension() { return agentExtension; }
        public void setAgentExtension(String agentExtension) { this.agentExtension = agentExtension; }
        public int getMaxConcurrentCalls() { return maxConcurrentCalls; }
        public void setMaxConcurrentCalls(int maxConcurrentCalls) { this.maxConcurrentCalls = maxConcurrentCalls; }
        public String getDtmfTransferDigit() { return dtmfTransferDigit; }
        public void setDtmfTransferDigit(String dtmfTransferDigit) { this.dtmfTransferDigit = dtmfTransferDigit; }
        public int getSilenceTimeoutSeconds() { return silenceTimeoutSeconds; }
        public void setSilenceTimeoutSeconds(int silenceTimeoutSeconds) { this.silenceTimeoutSeconds = silenceTimeoutSeconds; }
    }

    public static class Vad {
        private int rmsThreshold = 600;
        private int speechStartMs = 120;
        private int tailSilenceMs = 600;
        private boolean bargeInEnabled = true;

        public int getRmsThreshold() { return rmsThreshold; }
        public void setRmsThreshold(int rmsThreshold) { this.rmsThreshold = rmsThreshold; }
        public int getSpeechStartMs() { return speechStartMs; }
        public void setSpeechStartMs(int speechStartMs) { this.speechStartMs = speechStartMs; }
        public int getTailSilenceMs() { return tailSilenceMs; }
        public void setTailSilenceMs(int tailSilenceMs) { this.tailSilenceMs = tailSilenceMs; }
        public boolean isBargeInEnabled() { return bargeInEnabled; }
        public void setBargeInEnabled(boolean bargeInEnabled) { this.bargeInEnabled = bargeInEnabled; }
    }
}
