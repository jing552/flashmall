package com.flashmall.order.service;

import com.flashmall.order.config.OrderAutoConfirmProperties;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderAutoConfirmScheduler {

    private static final Logger log = LoggerFactory.getLogger(OrderAutoConfirmScheduler.class);

    private final OrderAutoConfirmService autoConfirmService;
    private final OrderAutoConfirmProperties properties;

    public OrderAutoConfirmScheduler(OrderAutoConfirmService autoConfirmService,
                                     OrderAutoConfirmProperties properties) {
        this.autoConfirmService = autoConfirmService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${flashmall.order.auto-confirm-fixed-delay-ms:600000}",
            initialDelayString = "${flashmall.order.auto-confirm-initial-delay-ms:60000}")
    public void run() {
        if (!properties.autoConfirmEnabled()) {
            return;
        }
        try {
            LocalDateTime cutoff = LocalDateTime.now().minus(properties.autoConfirmTimeout());
            int confirmed = autoConfirmService.autoConfirmOverdueSubOrders(cutoff);
            if (confirmed > 0) {
                log.info("Auto confirmed {} overdue shipped sub-order(s)", confirmed);
            }
        } catch (RuntimeException ex) {
            log.warn("Auto confirm job failed: {}", ex.getMessage());
        }
    }
}
