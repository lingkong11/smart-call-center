package com.smartcallcenter.integration;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** Mandatory wrapper for all outbound provider calls; always emits a sanitized log entry. */
@Component
public class ThirdPartyInvoker {

    private final AsyncLogSink sink;

    public ThirdPartyInvoker(AsyncLogSink sink) {
        this.sink = sink;
    }

    public <T> T invoke(String provider, String api, String endpoint, String requestBody, Callable<T> action)
            throws Exception {
        ThirdPartyCallLog entry = base(provider, api, endpoint, requestBody);
        long start = System.nanoTime();
        try {
            T result = action.call();
            finish(entry, start, "SUCCESS", null, result == null ? "" : result.toString());
            return result;
        } catch (Exception e) {
            finish(entry, start, "ERROR", e.getClass().getSimpleName(), e.getMessage());
            throw e;
        } finally {
            sink.enqueue(entry);
        }
    }

    public <T> T invokeWithCallId(String callId, String provider, String api, String endpoint,
                                  String requestBody, Callable<T> action) throws Exception {
        ThirdPartyCallLog entry = base(provider, api, endpoint, requestBody);
        entry.setCallId(callId);
        long start = System.nanoTime();
        try {
            T result = action.call();
            finish(entry, start, "SUCCESS", null, result == null ? "" : result.toString());
            return result;
        } catch (Exception e) {
            finish(entry, start, "ERROR", e.getClass().getSimpleName(), e.getMessage());
            throw e;
        } finally {
            sink.enqueue(entry);
        }
    }

    public void record(String provider, String api, String endpoint, String requestBody,
                       String status, String errorCode, String errorMessage, long latencyMs) {
        ThirdPartyCallLog entry = base(provider, api, endpoint, requestBody);
        entry.setStatus(status);
        entry.setErrorCode(errorCode);
        entry.setErrorMessageMasked(Sanitizer.maskText(errorMessage));
        entry.setLatencyMs((int) Math.max(0, latencyMs));
        entry.setOccurredAt(LocalDateTime.now());
        sink.enqueue(entry);
    }

    private ThirdPartyCallLog base(String provider, String api, String endpoint, String requestBody) {
        ThirdPartyCallLog entry = new ThirdPartyCallLog();
        entry.setProvider(provider);
        entry.setApi(api);
        entry.setEndpointMasked(Sanitizer.maskEndpoint(endpoint));
        entry.setRequestDigest(Sanitizer.digest(requestBody));
        entry.setTraceId(TraceContext.current());
        entry.setRetryCount(0);
        return entry;
    }

    private void finish(ThirdPartyCallLog entry, long start, String status, String errorCode, String response) {
        entry.setStatus(status);
        entry.setErrorCode(errorCode);
        entry.setErrorMessageMasked(Sanitizer.maskText(errorMessageOf(errorCode, response)));
        entry.setResponseDigest(Sanitizer.digest(response));
        entry.setLatencyMs((int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        entry.setFirstByteMs(entry.getLatencyMs());
        entry.setOccurredAt(LocalDateTime.now());
    }

    private static String errorMessageOf(String errorCode, String response) {
        return errorCode == null ? "" : errorCode + ":" + response;
    }
}
