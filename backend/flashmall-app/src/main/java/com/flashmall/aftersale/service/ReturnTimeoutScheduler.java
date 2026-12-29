package com.flashmall.aftersale.service;

import com.flashmall.aftersale.config.ReturnProperties;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReturnTimeoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReturnTimeoutScheduler.class);

    private final OrderReturnService returnService;
    private final ReturnProperties properties;

    public ReturnTimeoutScheduler(OrderReturnService returnService, ReturnProperties properties) {
        this.returnService = returnService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${flashmall.returns.fixed-delay-ms:600000}",
            initialDelayString = "${flashmall.returns.initial-delay-ms:60000}")
    public void run() {
        if (!properties.enabled()) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            int closed = returnService.closeExpiredPendingReviews(now.minus(properties.reviewTimeout()));
            int completed = returnService.autoReceiveOverdueReturns(now.minus(properties.receiveTimeout()));
            if (closed > 0 || completed > 0) {
                log.info("Return timeout job processed: autoClosed={}, autoCompleted={}", closed, completed);
            }
        } catch (RuntimeException ex) {
            log.warn("Return timeout job failed: {}", ex.getMessage());
        }
    }
}
