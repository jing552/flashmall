package com.flashmall.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

public class AiSseSink {

    private static final Logger log = LoggerFactory.getLogger(AiSseSink.class);
    private static final long HEARTBEAT_SECONDS = 15L;
    private static final ScheduledExecutorService HEARTBEAT_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ai-sse-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    private final SseEmitter emitter;
    private final ObjectMapper objectMapper;
    private final ScheduledFuture<?> heartbeat;
    private volatile Runnable onDisconnect;
    private boolean completed;

    public AiSseSink(SseEmitter emitter, ObjectMapper objectMapper) {
        this.emitter = emitter;
        this.objectMapper = objectMapper;
        this.heartbeat = HEARTBEAT_EXECUTOR.scheduleAtFixedRate(
                this::sendHeartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    public SseEmitter emitter() {
        return emitter;
    }

    public void setOnDisconnect(Runnable onDisconnect) {
        this.onDisconnect = onDisconnect;
    }

    public synchronized void send(String eventName, Object payload) {
        if (completed) {
            return;
        }
        try {
            String json = payload instanceof String text ? text : objectMapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(eventName).data(json));
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize AI SSE payload for {}: {}", eventName, ex.getMessage());
        } catch (IOException | RuntimeException ex) {
            log.debug("AI SSE client disconnected while sending {}: {}", eventName, ex.getMessage());
            boolean notify = !completed;
            closeQuietly();
            if (notify) {
                notifyDisconnect();
            }
        }
    }

    public synchronized void complete() {
        if (completed) {
            return;
        }
        closeQuietly();
    }

    private synchronized void sendHeartbeat() {
        if (completed) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().comment("keepalive"));
        } catch (IOException | RuntimeException ex) {
            log.debug("AI SSE heartbeat failed, closing sink: {}", ex.getMessage());
            boolean notify = !completed;
            closeQuietly();
            if (notify) {
                notifyDisconnect();
            }
        }
    }

    private void notifyDisconnect() {
        Runnable callback = onDisconnect;
        if (callback == null) {
            return;
        }
        onDisconnect = null;
        try {
            callback.run();
        } catch (RuntimeException ex) {
            log.debug("AI SSE disconnect callback failed: {}", ex.getMessage());
        }
    }

    private void closeQuietly() {
        completed = true;
        if (heartbeat != null) {
            heartbeat.cancel(false);
        }
        try {
            emitter.complete();
        } catch (RuntimeException ex) {
            log.debug("AI SSE complete failed: {}", ex.getMessage());
        }
    }
}
