package com.flashmall.order.mq;

import com.flashmall.order.config.OrderProperties;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.ObjectProvider;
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

    /**
     * Batch-enabled listener factory for the order-create queue. Returns null when RabbitMQ
     * auto-configuration is excluded (unit/slice tests without a broker), in which case no
     * {@code @RabbitListener} endpoint is registered anyway.
     */
    @Bean(name = "orderCreateContainerFactory")
    public SimpleRabbitListenerContainerFactory orderCreateContainerFactory(
            ObjectProvider<ConnectionFactory> connectionFactoryProvider, OrderProperties orderProperties) {
        ConnectionFactory connectionFactory = connectionFactoryProvider.getIfAvailable();
        if (connectionFactory == null) {
            return null;
        }
        int concurrency = Math.max(1, orderProperties.createConcurrency());
        int batchSize = Math.max(1, orderProperties.createBatchSize());
        long receiveTimeout = Math.max(1L, orderProperties.createBatchTimeout().toMillis());
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setConcurrentConsumers(concurrency);
        factory.setMaxConcurrentConsumers(concurrency);
        factory.setPrefetchCount(Math.max(batchSize * 2, 100));
        factory.setBatchListener(true);
        factory.setConsumerBatchEnabled(true);
        factory.setBatchSize(batchSize);
        factory.setReceiveTimeout(receiveTimeout);
        factory.setMissingQueuesFatal(false);
        return factory;
    }
}
