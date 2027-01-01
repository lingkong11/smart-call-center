package com.smartcallcenter.integration;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Batches third-party logs off the audio path; falls back to local file on DB failure. */
@Component
public class AsyncLogSink {

    private static final Logger log = LoggerFactory.getLogger(AsyncLogSink.class);
    private static final Path FALLBACK_FILE = Path.of("logs", "third-party-fallback.ndjson");

    private final ThirdPartyCallLogMapper mapper;
    private final BlockingQueue<ThirdPartyCallLog> queue = new ArrayBlockingQueue<>(2048);
    private final Thread worker;

    public AsyncLogSink(ThirdPartyCallLogMapper mapper) {
        this.mapper = mapper;
        this.worker = new Thread(this::drainLoop, "third-party-log-writer");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    public void enqueue(ThirdPartyCallLog entry) {
        if (!queue.offer(entry)) {
            appendFallback(entry, "queue_full");
        }
    }

    /** Flushes queued rows synchronously, used on shutdown and in deterministic tests. */
    public int flush() {
        List<ThirdPartyCallLog> batch = new ArrayList<>();
        queue.drainTo(batch, 256);
        return persist(batch);
    }

    @PreDestroy
    public void shutdown() {
        flush();
        worker.interrupt();
    }

    private void drainLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            flush();
        }
        flush();
    }

    private int persist(List<ThirdPartyCallLog> batch) {
        if (batch.isEmpty()) {
            return 0;
        }
        try {
            for (ThirdPartyCallLog entry : batch) {
                mapper.insert(entry);
            }
            return batch.size();
        } catch (Exception e) {
            log.warn("third_party_call_log insert failed, falling back to local file: {}", e.getMessage());
            for (ThirdPartyCallLog entry : batch) {
                appendFallback(entry, "db_error");
            }
            return 0;
        }
    }

    private void appendFallback(ThirdPartyCallLog entry, String reason) {
        String line = reason + "|" + entry.getProvider() + "|" + entry.getApi() + "|"
                + entry.getTraceId() + "|" + entry.getStatus() + "|"
                + Sanitizer.maskText(entry.getErrorMessageMasked()) + "\n";
        try {
            Files.createDirectories(FALLBACK_FILE.getParent());
            Files.writeString(FALLBACK_FILE, line, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.error("Failed to append third-party log fallback file", e);
        }
    }
}
