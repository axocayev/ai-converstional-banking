package com.minibank.ai.tools;

import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class TransferReceiptWireTest {
    @Test void mapsFullBankResponseWithoutLosingAuthoritativeReceiptIdentity(){
        UUID transfer=UUID.randomUUID(),operation=UUID.randomUUID(),customer=UUID.randomUUID();
        var fields=new HashMap<String,Object>();fields.put("id",transfer);fields.put("operationId",operation);fields.put("customerId",customer);
        fields.put("sourceAccountId",UUID.randomUUID());fields.put("destinationAccountId",UUID.randomUUID());fields.put("amount","12.30");fields.put("currency","AZN");
        fields.put("status","COMPLETED");fields.put("reference","MBT-test");fields.put("idempotencyKey","ai-transfer:opaque");fields.put("createdAt","2026-11-06T12:00:00Z");fields.put("completedAt","2026-11-06T12:00:01Z");
        var mapper=new ObjectMapper();var receipt=mapper.readValue(mapper.writeValueAsString(fields),RestBankingApiClient.ReceiptWire.class).projection();
        assertEquals(transfer,receipt.id());assertEquals(operation,receipt.operationId());assertEquals(customer,receipt.customerId());assertEquals("ai-transfer:opaque",receipt.idempotencyKey());assertEquals("12.30",receipt.amount().toPlainString());
    }
}
