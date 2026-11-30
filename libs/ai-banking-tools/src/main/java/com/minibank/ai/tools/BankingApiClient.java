package com.minibank.ai.tools;

import java.util.*;

import com.minibank.ai.BankingContracts.*;

public interface BankingApiClient {
    record Identity(String subject, UUID customerId) {
    }

    Identity identity(org.springframework.security.oauth2.jwt.Jwt user, String correlation);

    List<Balance> balances(CustomerContext context);

    default Balance account(CustomerContext context, UUID id) {
        return balances(context).stream().filter(a -> a.accountId().equals(id)).findFirst().orElseThrow(() -> new BankingCallException(Status.NOT_FOUND, "BANK_RESOURCE_NOT_FOUND"));
    }

    Transactions transactions(CustomerContext context, UUID accountId, int page, int size);

    Loans loans(CustomerContext context, int page, int size);

    default List<LoanProduct> loanProducts(CustomerContext context) {
        throw new BankingCallException(Status.UNAVAILABLE, "PRODUCTS_UNAVAILABLE");
    }

    default Loan loan(CustomerContext context, UUID id) {
        throw new BankingCallException(Status.UNAVAILABLE, "LOAN_UNAVAILABLE");
    }

    default List<DepositProduct> depositProducts(CustomerContext context) {
        throw new BankingCallException(Status.UNAVAILABLE, "PRODUCTS_UNAVAILABLE");
    }

    List<Deposit> deposits(CustomerContext context, int page, int size);

    default Deposit deposit(CustomerContext context, UUID id) {
        throw new BankingCallException(Status.UNAVAILABLE, "DEPOSIT_UNAVAILABLE");
    }

    default List<TransferHistoryItem> transfers(CustomerContext context,int limit) { throw new BankingCallException(Status.UNAVAILABLE,"TRANSFER_HISTORY_UNAVAILABLE"); }

    TransferPreview preview(CustomerContext context, TransferInput input);

    default Recipient resolveRecipient(CustomerContext context,String identifier) { throw new BankingCallException(Status.UNAVAILABLE,"RECIPIENT_UNAVAILABLE"); }

    default TransferReceipt executeTransfer(CustomerContext context,TransferInput input,String key) { throw new BankingCallException(Status.UNAVAILABLE,"TRANSFER_UNAVAILABLE"); }

    default Optional<TransferReceipt> findTransfer(CustomerContext context,String key,UUID operationId) { throw new BankingCallException(Status.UNAVAILABLE,"RECEIPT_UNAVAILABLE"); }

    Operation transfer(CustomerContext context, TransferInput input, String idempotencyKey);

    Operation applyLoan(CustomerContext context, LoanInput input, String idempotencyKey);

    Operation openDeposit(CustomerContext context, DepositInput input, String idempotencyKey);
}
