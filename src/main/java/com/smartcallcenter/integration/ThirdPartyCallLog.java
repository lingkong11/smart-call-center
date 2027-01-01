package com.smartcallcenter.integration;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** One outbound HTTP/WS interaction; tenant_id is injected by MyBatis-Plus. */
@TableName("third_party_call_log")
public class ThirdPartyCallLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String callId;
    private String traceId;
    private String provider;
    private String api;
    private String endpointMasked;
    private String requestDigest;
    private String responseDigest;
    private String status;
    private String code;
    private Integer latencyMs;
    private Integer firstByteMs;
    private Integer tokensIn;
    private Integer tokensOut;
    private Integer bytesIn;
    private Integer bytesOut;
    private Integer retryCount;
    private String errorCode;
    private String errorMessageMasked;
    private LocalDateTime occurredAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCallId() { return callId; }
    public void setCallId(String callId) { this.callId = callId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getApi() { return api; }
    public void setApi(String api) { this.api = api; }
    public String getEndpointMasked() { return endpointMasked; }
    public void setEndpointMasked(String endpointMasked) { this.endpointMasked = endpointMasked; }
    public String getRequestDigest() { return requestDigest; }
    public void setRequestDigest(String requestDigest) { this.requestDigest = requestDigest; }
    public String getResponseDigest() { return responseDigest; }
    public void setResponseDigest(String responseDigest) { this.responseDigest = responseDigest; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public Integer getFirstByteMs() { return firstByteMs; }
    public void setFirstByteMs(Integer firstByteMs) { this.firstByteMs = firstByteMs; }
    public Integer getTokensIn() { return tokensIn; }
    public void setTokensIn(Integer tokensIn) { this.tokensIn = tokensIn; }
    public Integer getTokensOut() { return tokensOut; }
    public void setTokensOut(Integer tokensOut) { this.tokensOut = tokensOut; }
    public Integer getBytesIn() { return bytesIn; }
    public void setBytesIn(Integer bytesIn) { this.bytesIn = bytesIn; }
    public Integer getBytesOut() { return bytesOut; }
    public void setBytesOut(Integer bytesOut) { this.bytesOut = bytesOut; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessageMasked() { return errorMessageMasked; }
    public void setErrorMessageMasked(String errorMessageMasked) { this.errorMessageMasked = errorMessageMasked; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
}
