package com.minibank.ai.tools;

import java.util.Objects;

import com.minibank.ai.BankingContracts.*;

/**
 * Server-only mutation API. Deliberately has NO @Tool annotations and is excluded from the LLM whitelist.
 */
public final class FinancialOperationTools {
    private final CustomerContext context;
    private final BankingApiClient api;
    private final ToolAuthorizationPolicy policy;

    public FinancialOperationTools(CustomerContext context, BankingApiClient api, ToolAuthorizationPolicy policy) {
        this.context = context;
        this.api = api;
        this.policy = policy;
    }

    public Result<Operation> createTransfer(TransferInput input, String stableKey) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.CREATE_TRANSFER, () -> {
            ToolCalls.key(stableKey);
            ToolCalls.amount(input.amount());
            Objects.requireNonNull(input.sourceAccountId());
            Objects.requireNonNull(input.destinationAccountId());
            if (!"AZN".equals(input.currency()) || input.sourceAccountId().equals(input.destinationAccountId()))
                throw new IllegalArgumentException();
            return api.transfer(context, input, stableKey);
        });
    }

    public Result<Operation> applyLoan(LoanInput input, String stableKey) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.APPLY_LOAN, () -> {
            ToolCalls.key(stableKey);
            ToolCalls.amount(input.amount());
            Objects.requireNonNull(input.productId());
            Objects.requireNonNull(input.disbursementAccountId());
            if (input.termMonths() < 1 || input.termMonths() > 360) throw new IllegalArgumentException();
            return api.applyLoan(context, input, stableKey);
        });
    }

    public Result<Operation> openDeposit(DepositInput input, String stableKey) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.OPEN_DEPOSIT, () -> {
            ToolCalls.key(stableKey);
            ToolCalls.amount(input.amount());
            Objects.requireNonNull(input.productId());
            Objects.requireNonNull(input.sourceAccountId());
            if (input.termMonths() < 1 || input.termMonths() > 120) throw new IllegalArgumentException();
            return api.openDeposit(context, input, stableKey);
        });
    }
}
