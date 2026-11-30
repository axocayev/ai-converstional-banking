package com.minibank.account;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Trusted command, constructed only after service and delegated-customer authorization. */
record PostingCommand(UUID operationId, String key, UUID referenceId, OperationType type,
        UUID sourceId, UUID destinationId, BigDecimal amount, String currency, String description,
        String caller, String actor, UUID sourceCustomer, UUID destinationCustomer) {
    String hash() {
        try {
            // Length-prefix each field so free-form descriptions cannot introduce ambiguities.
            var data = new StringBuilder();
            for (Object value : new Object[]{referenceId,type,sourceId,destinationId,amount.toPlainString(),currency,description,caller,actor}) {
                String text = String.valueOf(value); data.append(text.length()).append(':').append(text);
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
