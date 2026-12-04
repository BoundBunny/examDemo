package com.lixu.ceremony.realtime;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "lixu.events";
    public static final String REALTIME_QUEUE = "lixu.realtime";

    @Bean public Queue realtimeQueue() {
        return QueueBuilder.durable(REALTIME_QUEUE).deadLetterExchange("")
            .deadLetterRoutingKey(REALTIME_QUEUE + ".dead").build();
    }
    @Bean public Queue realtimeDeadQueue() { return new Queue(REALTIME_QUEUE + ".dead", true); }
    @Bean public Binding realtimeBinding(Queue realtimeQueue, TopicExchange lixuEventsExchange) {
        return BindingBuilder.bind(realtimeQueue).to(lixuEventsExchange).with("#");
    }

    @Bean
    public TopicExchange lixuEventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(org.springframework.amqp.rabbit.connection.ConnectionFactory cf) {
        RabbitTemplate template = new RabbitTemplate(cf);
        template.setMandatory(true);
        return template;
    }
}
