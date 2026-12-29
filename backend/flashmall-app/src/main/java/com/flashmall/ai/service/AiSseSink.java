package com.flashmall.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

public class AiSseSink {

    private static final Logger log = LoggerFactory.getLogger(AiSseSink.class);

    private final SseEmitter emitter;
    private final ObjectMapper objectMapper;
    private boolean completed;

    public AiSseSink(SseEmitter emitter, ObjectMapper objectMapper) {
        this.emitter = emitter;
        this.objectMapper = objectMapper;
    }

    public SseEmitter emitter() {
        return emitter;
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
        } catch (IOException | IllegalStateException ex) {
            log.debug("AI SSE client disconnected while sending {}: {}", eventName, ex.getMessage());
        }
    }

    public synchronized void complete() {
        if (completed) {
            return;
        }
        completed = true;
        try {
            emitter.complete();
        } catch (RuntimeException ex) {
            log.debug("AI SSE complete failed: {}", ex.getMessage());
        }
    }
}
