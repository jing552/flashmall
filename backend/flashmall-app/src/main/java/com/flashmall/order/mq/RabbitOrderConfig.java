package com.flashmall.order.mq;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitOrderConfig {

    public static final String DELAY_EXCHANGE = "flashmall.order.delay.exchange";
    public static final String DELAY_QUEUE = "flashmall.order.delay.queue";
    public static final String DELAY_ROUTING_KEY = "order.delay";
    public static final String TIMEOUT_EXCHANGE = "flashmall.order.timeout.exchange";
    public static final String TIMEOUT_QUEUE = "flashmall.order.timeout.queue";
    public static final String TIMEOUT_ROUTING_KEY = "order.timeout";
    public static final String CREATE_EXCHANGE = "flashmall.order.create.exchange";
    public static final String CREATE_QUEUE = "flashmall.order.create.queue";
    public static final String CREATE_ROUTING_KEY = "order.create";

    @Bean
    public Declarables orderTimeoutDeclarables() {
        DirectExchange delayExchange = new DirectExchange(DELAY_EXCHANGE, true, false);
        DirectExchange timeoutExchange = new DirectExchange(TIMEOUT_EXCHANGE, true, false);
        Queue delayQueue = QueueBuilder.durable(DELAY_QUEUE)
                .deadLetterExchange(TIMEOUT_EXCHANGE)
                .deadLetterRoutingKey(TIMEOUT_ROUTING_KEY)
                .build();
        Queue timeoutQueue = QueueBuilder.durable(TIMEOUT_QUEUE).build();
        return new Declarables(
                delayExchange,
                delayQueue,
                timeoutExchange,
                timeoutQueue,
                BindingBuilder.bind(delayQueue).to(delayExchange).with(DELAY_ROUTING_KEY),
                BindingBuilder.bind(timeoutQueue).to(timeoutExchange).with(TIMEOUT_ROUTING_KEY));
    }

    @Bean
    public Declarables orderCreateDeclarables() {
        DirectExchange createExchange = new DirectExchange(CREATE_EXCHANGE, true, false);
        Queue createQueue = QueueBuilder.durable(CREATE_QUEUE).build();
        return new Declarables(
                createExchange,
                createQueue,
                BindingBuilder.bind(createQueue).to(createExchange).with(CREATE_ROUTING_KEY));
    }
}
