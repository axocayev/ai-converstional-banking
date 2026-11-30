package com.minibank.card;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration @EnableScheduling
@ConditionalOnProperty(name="minibank.cards.rabbit-enabled",havingValue="true",matchIfMissing=true)
public class CardMessagingConfiguration {
    @Bean TopicExchange cardExchange() { return new TopicExchange("minibank.cards",true,false); }
    @Bean Queue cardEventQueue() { return new Queue("minibank.cards.events",true); }
    @Bean Binding cardBinding(Queue cardEventQueue,TopicExchange cardExchange) { return BindingBuilder.bind(cardEventQueue).to(cardExchange).with("card.#"); }
    @Bean CardEventSender cardEventSender(RabbitTemplate rabbit,@Value("${minibank.cards.confirm-timeout-ms:5000}") long timeout) {
        rabbit.setMandatory(true);
        return (id,type,route,payload,correlationId) -> {
            var properties=new MessageProperties(); properties.setContentType("application/json"); properties.setContentEncoding("UTF-8");
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT); properties.setMessageId(id.toString()); properties.setType(type);
            if(correlationId!=null) { properties.setCorrelationId(correlationId); properties.setHeader("X-Correlation-ID",correlationId); }
            var confirmation=new CorrelationData(id.toString());
            rabbit.send("minibank.cards",route,new Message(payload.getBytes(StandardCharsets.UTF_8),properties),confirmation);
            var result=confirmation.getFuture().get(timeout,TimeUnit.MILLISECONDS);
            if(!result.ack() || confirmation.getReturned()!=null) throw new IllegalStateException("Card event was not confirmed and routed");
        };
    }
}
