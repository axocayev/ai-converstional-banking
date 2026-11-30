package com.minibank.ai.tools;

import java.util.*;
import java.math.BigDecimal;

import dev.langchain4j.agent.tool.Tool;
import com.minibank.ai.BankingContracts.*;

public final class TransferTools {
    private final CustomerContext context;
    private final BankingApiClient api;
    private final ToolAuthorizationPolicy policy;

    public TransferTools(CustomerContext context, BankingApiClient api, ToolAuthorizationPolicy policy) {
        this.context = context;
        this.api = api;
        this.policy = policy;
    }

    @Tool("Preview an AZN transfer from an owned account. Advisory only; never moves money")
    public Result<TransferPreview> transferPreview(UUID sourceAccountId, UUID destinationAccountId, BigDecimal amount) {
        return ToolCalls.run(context, policy, ToolAuthorizationPolicy.Method.TRANSFER_PREVIEW, () -> {
            Objects.requireNonNull(sourceAccountId);
            Objects.requireNonNull(destinationAccountId);
            ToolCalls.amount(amount);
            if (sourceAccountId.equals(destinationAccountId))
                throw new IllegalArgumentException("Accounts must differ");
            return api.preview(context, new TransferInput(sourceAccountId, destinationAccountId, amount, "AZN"));
        });
    }
    @Tool("Read the authenticated customer's most recent transfers, newest first. Limit 1 to 20; never creates or executes transfers")
    public Result<List<TransferHistoryItem>> getRecentTransfers(int limit) {
        return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.TRANSFERS,()->{
            ToolCalls.page(0,limit);
            return api.transfers(context,limit);
        });
    }
}
