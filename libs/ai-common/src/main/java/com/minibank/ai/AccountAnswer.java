package com.minibank.ai;

import java.util.List;
import java.time.Instant;

/**
 * Chat projections contain stable conversation-local aliases, never raw account identifiers.
 */
public record AccountAnswer(String status, String displayText, List<AccountSummary> accounts,
                            List<TransactionSummary> transactions,
                            boolean selectionRequired) implements java.io.Serializable {
    public AccountAnswer {
        accounts = List.copyOf(accounts);
        transactions = List.copyOf(transactions);
    }

    public record AccountSummary(String accountRef, String maskedAccountNumber, String balance, String currency,
                                 String status) implements java.io.Serializable {
    }

    public record TransactionSummary(String accountRef, String direction, String amount, String currency,
                                     Instant bookingTime) implements java.io.Serializable {
    }
}
