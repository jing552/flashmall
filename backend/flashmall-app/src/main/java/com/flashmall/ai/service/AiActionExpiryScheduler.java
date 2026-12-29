package com.flashmall.ai.service;

import com.flashmall.ai.model.AiPendingAction;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiActionExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(AiActionExpiryScheduler.class);

    private final AiActionService actionService;
    private final AiChatService chatService;
    private final MeterRegistry meterRegistry;

    public AiActionExpiryScheduler(AiActionService actionService, AiChatService chatService,
                                   MeterRegistry meterRegistry) {
        this.actionService = actionService;
        this.chatService = chatService;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${flashmall.ai.action-expire-scan-ms:30000}",
            initialDelayString = "${flashmall.ai.action-expire-initial-delay-ms:30000}")
    public void expirePendingActions() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<AiPendingAction> expired = actionService.findExpiredPending(now);
            for (AiPendingAction action : expired) {
                if (actionService.expireIfPending(action.actionNo(), now)) {
                    meterRegistry.counter("flashmall.ai.actions", "status", "expired").increment();
                    chatService.expireAction(action);
                }
            }
        } catch (RuntimeException ex) {
            log.warn("AI pending action expiry job failed: {}", ex.getMessage());
        }
    }
}
