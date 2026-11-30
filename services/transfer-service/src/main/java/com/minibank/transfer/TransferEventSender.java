package com.minibank.transfer;

import java.util.UUID;
@FunctionalInterface
public interface TransferEventSender {
    void send(UUID id,String type,String routingKey,String payload,String correlationId) throws Exception;
}
