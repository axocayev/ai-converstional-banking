package com.minibank.ai;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/**
 * Minimal public tool projections, never JPA entities or credential carriers.
 */
public final class BankingContracts {
    private BankingContracts() {
    }

    public enum Status {OK, DENIED, INVALID, NOT_FOUND, UNAVAILABLE, UNCERTAIN}

    public record Result<T>(Status status, String code, T data) {
    }

    public record Balance(UUID accountId, String currency, BigDecimal availableBalance, String status,
                          String maskedAccountNumber) {
        public Balance(UUID accountId, String currency, BigDecimal availableBalance, String status) {
            this(accountId, currency, availableBalance, status, "****");
        }
    }

    public record Transaction(String direction, BigDecimal amount, String currency, Instant bookingTime) {
    }

    public record Transactions(List<Transaction> items, int page, int size, long totalElements) {
    }

    public record LoanProduct(UUID id, String name, BigDecimal annualInterestRate, BigDecimal minAmount,
                              BigDecimal maxAmount, int minTermMonths, int maxTermMonths, boolean active,
                              String currency) {
    }

    public record LoanEstimate(UUID productId, BigDecimal amount, int termMonths, BigDecimal annualInterestRate,
                               BigDecimal monthlyPayment) {
    }

    public record Loan(UUID id, BigDecimal principal, BigDecimal remainingPrincipal, BigDecimal annualInterestRate,
                       String status) {
    }

    public record DepositProduct(UUID id, String name, BigDecimal annualInterestRate, BigDecimal minAmount,
                                 int termMonths, boolean active) {
    }

    public record DepositEstimate(UUID productId, BigDecimal principal, BigDecimal annualInterestRate, int termMonths,
                                  BigDecimal expectedMaturityBalance) {
    }

    public record Deposit(UUID id, BigDecimal principal, BigDecimal annualInterestRate, LocalDate maturityDate,
                          BigDecimal expectedMaturityBalance, String status) {
    }

    public record TransferHistoryItem(UUID transferId,String maskedSourceAccountId,String maskedDestinationAccountId,
                                      BigDecimal amount,String currency,String status,String reference,Instant createdAt) {}

    public record TransferPreview(UUID sourceAccountId, UUID destinationAccountId, BigDecimal amount, String currency,
                                  boolean sufficientFunds, String status) {
    }

    public record Recipient(UUID accountId,String maskedAccountNumber,String currency) {}

    public record TransferReceipt(UUID id,UUID operationId,UUID sourceAccountId,UUID destinationAccountId,
                                  BigDecimal amount,String currency,String status,String reference,String failureCode,UUID customerId,String idempotencyKey) {}

    public record TransferInput(UUID sourceAccountId, UUID destinationAccountId, BigDecimal amount, String currency) {
    }

    public record LoanInput(UUID productId, UUID disbursementAccountId, BigDecimal amount, int termMonths) {
    }

    public record DepositInput(UUID productId, UUID sourceAccountId, BigDecimal amount, int termMonths) {
    }

    public record Operation(UUID id, String status, String failureCode) {
    }

    public record Loans(List<Loan> items, int page, int size, long totalElements) {
    }
}
