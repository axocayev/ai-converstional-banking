package com.minibank.transfer;

import java.util.UUID;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
@Component
public class TransferOutbox {
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;
    public TransferOutbox(JdbcTemplate jdbc,ObjectMapper mapper) { this.jdbc=jdbc;this.mapper=mapper; }
    void completed(Transfer transfer) {
        UUID id=UUID.randomUUID();Instant now=Instant.now();
        var event=new TransferCompleted(id,"TransferCompleted",1,now,transfer.getId(),transfer.getOperationId(),transfer.getCustomerId(),transfer.getSourceAccountId(),
                transfer.getDestinationAccountId(),transfer.getAmount().toPlainString(),transfer.getCurrency(),transfer.getReference());
        jdbc.update("insert into transfer_outbox(id,aggregate_id,payload,created_at,next_attempt_at,attempts,correlation_id) values(?,?,?,?,?,0,?)",id,transfer.getId(),mapper.writeValueAsString(new com.minibank.foundation.DomainEventEnvelope(id,"TransferCompleted",1,transfer.getId(),now,org.slf4j.MDC.get("correlationId"),java.util.Map.of("operationId",transfer.getOperationId().toString(),"currency",transfer.getCurrency()))),
                Timestamp.from(now),Timestamp.from(now),org.slf4j.MDC.get("correlationId"));
    }
}
