package com.flashmall.order.mq;

import com.flashmall.order.config.OrderProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class OrderTimeoutPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final OrderProperties orderProperties;

    public OrderTimeoutPublisher(RabbitTemplate rabbitTemplate, OrderProperties orderProperties) {
        this.rabbitTemplate = rabbitTemplate;
        this.orderProperties = orderProperties;
    }

    public void publishAfterCommit(Long orderId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(orderId);
                }
            });
        } else {
            send(orderId);
        }
    }

    private void send(Long orderId) {
        try {
            String expiration = String.valueOf(orderProperties.paymentTimeout().toMillis());
            rabbitTemplate.convertAndSend(RabbitOrderConfig.DELAY_EXCHANGE, RabbitOrderConfig.DELAY_ROUTING_KEY,
                    String.valueOf(orderId), message -> {
                        message.getMessageProperties().setExpiration(expiration);
                        message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        return message;
                    });
        } catch (RuntimeException ex) {
            log.error("Failed to schedule payment timeout for order {}", orderId, ex);
        }
    }
}
