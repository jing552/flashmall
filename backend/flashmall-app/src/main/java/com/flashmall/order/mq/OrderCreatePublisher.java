package com.flashmall.order.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.order.config.OrderProperties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class OrderCreatePublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final OrderProperties orderProperties;

    public OrderCreatePublisher(RabbitTemplate rabbitTemplate, ObjectMapper objectMapper,
                                OrderProperties orderProperties) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
        this.orderProperties = orderProperties;
    }

    public void publish(OrderCreateMessage message) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialise order create message", ex);
        }
        CorrelationData correlationData = new CorrelationData(message.orderNo());
        rabbitTemplate.convertAndSend(RabbitOrderConfig.CREATE_EXCHANGE, RabbitOrderConfig.CREATE_ROUTING_KEY,
                payload, amqpMessage -> {
                    amqpMessage.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    amqpMessage.getMessageProperties().setMessageId(message.orderNo());
                    return amqpMessage;
                }, correlationData);
        waitForConfirm(message.orderNo(), correlationData);
    }

    private void waitForConfirm(String orderNo, CorrelationData correlationData) {
        long timeoutMillis = Math.max(100L, orderProperties.publishConfirmTimeout().toMillis());
        try {
            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(timeoutMillis, TimeUnit.MILLISECONDS);
            if (confirm == null || !confirm.isAck()) {
                throw new IllegalStateException("RabbitMQ nacked order create message: " + orderNo);
            }
            if (correlationData.getReturned() != null) {
                throw new IllegalStateException("Order create message was unroutable: " + orderNo);
            }
        } catch (TimeoutException ex) {
            throw new IllegalStateException("Timed out waiting for publisher confirm: " + orderNo, ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for publisher confirm: " + orderNo, ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Publisher confirm failed: " + orderNo, ex.getCause());
        }
    }
}
