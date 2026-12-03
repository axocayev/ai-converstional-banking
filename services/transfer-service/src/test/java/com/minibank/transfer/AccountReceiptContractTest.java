package com.minibank.transfer;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class AccountReceiptContractTest {
    @Test void readsAccountLedgerEnvelopeWithoutDependingOnDomainEntities() {
        UUID operation=UUID.randomUUID(),transfer=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
        String json="""
            {"operationId":"%s","transferId":"%s","status":"POSTED","errorStatus":null,"errorCode":null,"errorMessage":null,
             "operation":{"operationId":"%s","referenceId":"%s","type":"TRANSFER","status":"POSTED",
               "sourceBalance":"9.00","destinationBalance":"1.00","createdAt":"2026-11-02T00:00:00Z",
               "entries":[{"id":"%s","operationId":"%s","accountId":"%s","direction":"DEBIT","amount":"1.00","currency":"AZN","bookingTime":"2026-11-02T00:00:00Z","description":"Transfer"},
                          {"id":"%s","operationId":"%s","accountId":"%s","direction":"CREDIT","amount":"1.00","currency":"AZN","bookingTime":"2026-11-02T00:00:00Z","description":"Transfer"}]}}
            """.formatted(operation,transfer,operation,transfer,UUID.randomUUID(),operation,a,UUID.randomUUID(),operation,b);
        var outcome=new ObjectMapper().readValue(json,AccountPostingClient.Outcome.class);
        var work=new TransferWork(transfer,operation,"key",a,b,new java.math.BigDecimal("1.00"),"AZN","Transfer",UUID.randomUUID(),java.time.Instant.now());
        assertTrue(TransferProcessor.terminal(work,outcome));
    }
}
