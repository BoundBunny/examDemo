package com.lixu.ceremony.realtime;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "lixu.events";

    @Bean
    public TopicExchange lixuEventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(org.springframework.amqp.rabbit.connection.ConnectionFactory cf) {
        return new RabbitTemplate(cf);
    }
}
