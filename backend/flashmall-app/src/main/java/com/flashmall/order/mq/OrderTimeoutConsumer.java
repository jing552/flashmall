package com.flashmall.order.mq;

import com.flashmall.order.service.OrderCancellationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class OrderTimeoutConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutConsumer.class);

    private final OrderCancellationService orderCancellationService;

    public OrderTimeoutConsumer(OrderCancellationService orderCancellationService) {
        this.orderCancellationService = orderCancellationService;
    }

    @RabbitListener(queues = RabbitOrderConfig.TIMEOUT_QUEUE)
    public void onOrderTimeout(String message) {
        try {
            Long orderId = Long.valueOf(message.trim());
            boolean cancelled = orderCancellationService.cancelExpired(orderId);
            log.info("Payment timeout message handled, orderId={}, cancelled={}", orderId, cancelled);
        } catch (NumberFormatException ex) {
            log.warn("Ignored malformed order timeout message: {}", message);
        }
    }
}
