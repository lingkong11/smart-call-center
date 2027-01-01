package com.smartcallcenter.metrics;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("call_insight")
public class CallInsight {

    @TableId(value = "call_id", type = IdType.INPUT)
    private String callId;
    private String summary;
    private String intentTags;
    private String sentimentTag;
    private String leadGrade;
    private Boolean goalAchieved;
    private String qaAdvice;
    private String traceId;
    private LocalDateTime createdAt;

    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getIntentTags() { return intentTags; }
    public void setIntentTags(String intentTags) { this.intentTags = intentTags; }
    public String getSentimentTag() { return sentimentTag; }
    public void setSentimentTag(String sentimentTag) { this.sentimentTag = sentimentTag; }
    public String getLeadGrade() { return leadGrade; }
    public void setLeadGrade(String leadGrade) { this.leadGrade = leadGrade; }
    public Boolean getGoalAchieved() { return goalAchieved; }
    public void setGoalAchieved(Boolean goalAchieved) { this.goalAchieved = goalAchieved; }
    public String getQaAdvice() { return qaAdvice; }
    public void setQaAdvice(String qaAdvice) { this.qaAdvice = qaAdvice; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
