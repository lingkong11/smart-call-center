package com.smartcallcenter.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("turns")
public class Turn {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String callId;
    private Integer seq;
    private String role;
    private String text;
    private String toolName;
    private String toolResultJson;
    private String playbackStatus;
    private Boolean bargeIn;
    private Integer asrMs;
    private Integer llmMs;
    private Integer ttsMs;
    private Integer retrievalMs;
    private Integer firstTokenMs;
    private Integer tokensIn;
    private Integer tokensOut;
    private Boolean ragHit;
    private String ragChunkIds;
    private String intent;
    private String slotsJson;
    private String stage;
    private Boolean degraded;
    private String degradeReason;
    private String traceId;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public Integer getSeq() { return seq; }
    public void setSeq(Integer seq) { this.seq = seq; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }
    public String getToolResultJson() { return toolResultJson; }
    public void setToolResultJson(String toolResultJson) { this.toolResultJson = toolResultJson; }
    public String getPlaybackStatus() { return playbackStatus; }
    public void setPlaybackStatus(String playbackStatus) { this.playbackStatus = playbackStatus; }
    public Boolean getBargeIn() { return bargeIn; }
    public void setBargeIn(Boolean bargeIn) { this.bargeIn = bargeIn; }
    public Integer getAsrMs() { return asrMs; }
    public void setAsrMs(Integer asrMs) { this.asrMs = asrMs; }
    public Integer getLlmMs() { return llmMs; }
    public void setLlmMs(Integer llmMs) { this.llmMs = llmMs; }
    public Integer getTtsMs() { return ttsMs; }
    public void setTtsMs(Integer ttsMs) { this.ttsMs = ttsMs; }
    public Integer getRetrievalMs() { return retrievalMs; }
    public void setRetrievalMs(Integer retrievalMs) { this.retrievalMs = retrievalMs; }
    public Integer getFirstTokenMs() { return firstTokenMs; }
    public void setFirstTokenMs(Integer firstTokenMs) { this.firstTokenMs = firstTokenMs; }
    public Integer getTokensIn() { return tokensIn; }
    public void setTokensIn(Integer tokensIn) { this.tokensIn = tokensIn; }
    public Integer getTokensOut() { return tokensOut; }
    public void setTokensOut(Integer tokensOut) { this.tokensOut = tokensOut; }
    public Boolean getRagHit() { return ragHit; }
    public void setRagHit(Boolean ragHit) { this.ragHit = ragHit; }
    public String getRagChunkIds() { return ragChunkIds; }
    public void setRagChunkIds(String ragChunkIds) { this.ragChunkIds = ragChunkIds; }
    public String getIntent() { return intent; }
    public void setIntent(String intent) { this.intent = intent; }
    public String getSlotsJson() { return slotsJson; }
    public void setSlotsJson(String slotsJson) { this.slotsJson = slotsJson; }
    public String getStage() { return stage; }
    public void setStage(String stage) { this.stage = stage; }
    public Boolean getDegraded() { return degraded; }
    public void setDegraded(Boolean degraded) { this.degraded = degraded; }
    public String getDegradeReason() { return degradeReason; }
    public void setDegradeReason(String degradeReason) { this.degradeReason = degradeReason; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
