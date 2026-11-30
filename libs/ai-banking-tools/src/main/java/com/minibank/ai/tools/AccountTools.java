package com.minibank.ai.tools;

import java.util.*;

import dev.langchain4j.agent.tool.Tool;
import com.minibank.ai.BankingContracts.*;

/**
 * Customer-bound read tools; identifiers never establish ownership.
 */
public final class AccountTools {
    private final CustomerContext context;
    private final BankingApiClient api;
    private final ToolAuthorizationPolicy policy;

    public AccountTools(CustomerContext context, BankingApiClient api, ToolAuthorizationPolicy policy) {
        this.context = context;
        this.api = api;
        this.policy = policy;
    }

    @Tool("List the authenticated customer's current accounts. Accepts no identity arguments.")
    public Result<List<Balance>> getMyAccounts() {
        return accountBalances();
    }

    @Tool("Read the balance of an account; the account service independently verifies ownership.")
    public Result<Balance> getAccountBalance(UUID accountId) {
        return getAccountDetails(accountId);
    }

    @Tool("Read minimal details of an owned current account, including masked number, status, balance and currency.")
    public Result<Balance> getAccountDetails(UUID accountId) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.ACCOUNTS, () -> api.account(context, Objects.requireNonNull(accountId)));
    }

    @Tool("Read the most recent transactions for an owned account. Limit must be 1 to 20.")
    public Result<Transactions> getRecentTransactions(UUID accountId, int limit) {
        return accountTransactions(accountId, 0, limit);
    }

    @Tool("Calculate exact transaction sums for an owned account. direction: CREDIT, DEBIT or BOTH. " +
          "period: DAILY, WEEKLY, MONTHLY or TOTAL. fromDate and toDate: inclusive ISO dates (yyyy-MM-dd). " +
          "timeZone: IANA zone such as Asia/Baku. limit: 0 for all matches, or 1-20 for latest matching transactions. " +
          "Returns separate positive credit/debit totals and signed net (credit minus debit), grouped by currency. " +
          "Never calculate transaction sums yourself; use this tool. Weeks start Monday.")
    public Result<TransactionSums.Summary> sumTransactions(UUID accountId, String direction, String period,
            String fromDate, String toDate, String timeZone, int limit) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.TRANSACTIONS,
                () -> TransactionSums.calculate(api, context, accountId, direction, period,
                        fromDate, toDate, timeZone, limit));
    }

    // Compatibility for trusted Java callers; these aliases are not model tools.
    public Result<List<Balance>> accountBalances() {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.ACCOUNTS, () -> api.balances(context));
    }

    public Result<Transactions> accountTransactions(UUID accountId, int page, int size) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.TRANSACTIONS, () -> {
            Objects.requireNonNull(accountId);
            ToolCalls.page(page, size);
            return api.transactions(context, accountId, page, size);
        });
    }
}
