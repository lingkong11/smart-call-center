package com.smartcallcenter.metrics;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** One summary row per completed call; tenant_id is injected by MyBatis-Plus. */
@TableName("call_metrics")
public class CallMetrics {

    @TableId(value = "call_id", type = IdType.INPUT)
    private String callId;
    private String direction;
    private String endReason;
    private Integer ringMs;
    private Integer talkMs;
    private Integer totalMs;
    private Integer firstResponseMs;
    private Integer transferCount;
    private Integer bargeInCount;
    private Integer fallbackCount;
    private Integer toolCallCount;
    private Integer ragHitCount;
    private LocalDateTime createdAt;

    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public String getEndReason() { return endReason; }
    public void setEndReason(String endReason) { this.endReason = endReason; }
    public Integer getRingMs() { return ringMs; }
    public void setRingMs(Integer ringMs) { this.ringMs = ringMs; }
    public Integer getTalkMs() { return talkMs; }
    public void setTalkMs(Integer talkMs) { this.talkMs = talkMs; }
    public Integer getTotalMs() { return totalMs; }
    public void setTotalMs(Integer totalMs) { this.totalMs = totalMs; }
    public Integer getFirstResponseMs() { return firstResponseMs; }
    public void setFirstResponseMs(Integer firstResponseMs) { this.firstResponseMs = firstResponseMs; }
    public Integer getTransferCount() { return transferCount; }
    public void setTransferCount(Integer transferCount) { this.transferCount = transferCount; }
    public Integer getBargeInCount() { return bargeInCount; }
    public void setBargeInCount(Integer bargeInCount) { this.bargeInCount = bargeInCount; }
    public Integer getFallbackCount() { return fallbackCount; }
    public void setFallbackCount(Integer fallbackCount) { this.fallbackCount = fallbackCount; }
    public Integer getToolCallCount() { return toolCallCount; }
    public void setToolCallCount(Integer toolCallCount) { this.toolCallCount = toolCallCount; }
    public Integer getRagHitCount() { return ragHitCount; }
    public void setRagHitCount(Integer ragHitCount) { this.ragHitCount = ragHitCount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
