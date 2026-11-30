package com.minibank.transfer;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration
@ConditionalOnProperty(name="minibank.transfers.rabbit-enabled",havingValue="true",matchIfMissing=true)
public class TransferMessagingConfiguration {
    @Bean TopicExchange transferExchange() { return new TopicExchange("minibank.transfers",true,false); }
    @Bean Queue transferEventQueue() { return new Queue("minibank.transfers.events",true); }
    @Bean Binding transferBinding(Queue transferEventQueue,TopicExchange transferExchange) { return BindingBuilder.bind(transferEventQueue).to(transferExchange).with("transfer.#"); }
    @Bean TransferEventSender transferEventSender(RabbitTemplate rabbit,@Value("${minibank.transfers.confirm-timeout-ms:5000}") long timeout) {
        rabbit.setMandatory(true);
        return (id,type,route,payload,correlationId) -> {
            var properties=new MessageProperties(); properties.setContentType("application/json"); properties.setContentEncoding("UTF-8");
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT); properties.setMessageId(id.toString()); properties.setType(type);
            if(correlationId!=null) { properties.setCorrelationId(correlationId); properties.setHeader("X-Correlation-ID",correlationId); }
            var confirmation=new CorrelationData(id.toString());
            rabbit.send("minibank.transfers",route,new Message(payload.getBytes(StandardCharsets.UTF_8),properties),confirmation);
            var result=confirmation.getFuture().get(timeout,TimeUnit.MILLISECONDS);
            if(!result.ack() || confirmation.getReturned()!=null) throw new IllegalStateException("Transfer event was not confirmed and routed");
        };
    }
}
