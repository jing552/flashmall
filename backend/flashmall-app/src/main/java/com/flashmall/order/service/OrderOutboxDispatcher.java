package com.flashmall.order.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderOutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OrderOutboxDispatcher.class);

    private final OrderOutboxService outboxService;

    public OrderOutboxDispatcher(OrderOutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Scheduled(fixedDelayString = "${flashmall.order.outbox-dispatch-ms:5000}",
            initialDelayString = "${flashmall.order.outbox-initial-delay-ms:10000}")
    public void dispatchDueMessages() {
        try {
            int sent = outboxService.dispatchDue();
            if (sent > 0) {
                log.info("Outbox dispatched {} pending order message(s)", sent);
            }
        } catch (RuntimeException ex) {
            log.warn("Outbox dispatcher failed: {}", ex.getMessage());
        }
    }
}
