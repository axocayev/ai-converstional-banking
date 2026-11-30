package com.minibank.card;

import java.util.UUID;
@FunctionalInterface
public interface CardEventSender {
    void send(UUID id,String type,String routingKey,String payload,String correlationId) throws Exception;
}
