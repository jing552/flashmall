package com.flashmall.aipoc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.event.AgentEvent;
import java.io.IOException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/ai/poc")
public class PocController {

    private static final Logger log = LoggerFactory.getLogger(PocController.class);
    private static final long SSE_TIMEOUT_MS = 120_000L;

    private final PocAgentService agentService;
    private final ObjectMapper objectMapper;

    public PocController(PocAgentService agentService, ObjectMapper objectMapper) {
        this.agentService = agentService;
        this.objectMapper = objectMapper;
    }

    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestBody ChatRequest request) {
        if (isBlank(request.userId()) || isBlank(request.sessionId()) || isBlank(request.message())) {
            throw new IllegalArgumentException("userId、sessionId、message 均不能为空");
        }
        return streamEvents(agentService.streamChat(request.userId(), request.sessionId(), request.message()));
    }

    @PostMapping(value = "/confirm", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter confirm(@RequestBody ConfirmRequest request) {
        if (isBlank(request.userId()) || isBlank(request.sessionId())) {
            throw new IllegalArgumentException("userId、sessionId 不能为空");
        }
        return streamEvents(agentService.resume(request.userId(), request.sessionId(), request.approved()));
    }

    @PostMapping("/ping")
    public ResponseEntity<Map<String, Object>> ping() {
        return ResponseEntity.ok(Map.of("status", "UP", "framework", "AgentScope Java 2.0.5"));
    }

    private SseEmitter streamEvents(Flux<AgentEvent> events) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        events.subscribe(
                event -> send(emitter, event.getType().getValue(), toJson(event)),
                error -> {
                    log.warn("PoC agent call failed; returning generic fallback: {}", error.toString());
                    send(emitter, "FALLBACK", "{\"message\":\"AI 客服暂时无法处理，请稍后再试\"}");
                    emitter.complete();
                },
                emitter::complete);
        return emitter;
    }

    private void send(SseEmitter emitter, String eventName, String json) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(json));
        } catch (IOException | IllegalStateException ex) {
            log.debug("SSE client disconnected while sending {}: {}", eventName, ex.getMessage());
        }
    }

    private String toJson(AgentEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize agent event {}", event.getType(), ex);
            return "{\"type\":\"" + event.getType().getValue() + "\"}";
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record ChatRequest(String userId, String sessionId, String message) {
    }

    public record ConfirmRequest(String userId, String sessionId, boolean approved) {
    }
}
