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
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
