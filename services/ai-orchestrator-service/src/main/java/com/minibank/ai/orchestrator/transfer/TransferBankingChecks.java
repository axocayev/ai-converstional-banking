package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import com.minibank.foundation.ApiProblem;

/** Trusted API checks, shared by preparation and initial confirmation. Advisory; posting rechecks atomically. */
final class TransferBankingChecks {
    private final BankingApiClient api;
    TransferBankingChecks(BankingApiClient api){this.api=api;}
    List<Balance> getEligibleSourceAccounts(CustomerContext context){
        return api.balances(context).stream().filter(a->a.accountId()!=null&&"ACTIVE".equals(a.status())&&"AZN".equals(a.currency())&&a.availableBalance()!=null).toList();
    }
    Recipient resolveRecipientAccount(CustomerContext context,String identifier){
        if(identifier==null||!identifier.matches("[A-Za-z0-9-]{1,64}"))throw new ApiProblem(400,"INVALID_RECIPIENT","Use an exact account UUID or account number");
        Recipient result;
        try{result=api.resolveRecipient(context,identifier);}
        catch(BankingCallException failure){
            if(failure.status()==Status.NOT_FOUND)throw new ApiProblem(404,"RECIPIENT_NOT_FOUND","Recipient account was not found or is not eligible. Check the recipient account UUID or exact account number.");
            throw failure;
        }
        if(result==null||result.accountId()==null||!"AZN".equals(result.currency()))throw new ApiProblem(404,"RECIPIENT_NOT_FOUND","Recipient account unavailable");
        return new Recipient(result.accountId(),PendingTransferStore.mask(result.maskedAccountNumber()),"AZN");
    }
    Balance validateTransfer(CustomerContext context,TransferInput input){
        if(input==null||input.sourceAccountId()==null||input.destinationAccountId()==null||input.sourceAccountId().equals(input.destinationAccountId())
                ||!"AZN".equals(input.currency())||input.amount()==null||input.amount().signum()<=0||input.amount().scale()>2
                ||input.amount().compareTo(new java.math.BigDecimal("99999999999999999.99"))>0)
            throw new ApiProblem(400,"INVALID_TRANSFER","Use different accounts and a positive AZN amount with at most two decimal places");
        var source=api.account(context,input.sourceAccountId());
        if(source==null||!input.sourceAccountId().equals(source.accountId())||!"ACTIVE".equals(source.status())||!"AZN".equals(source.currency())||source.availableBalance()==null)
            throw new ApiProblem(403,"SOURCE_NOT_ELIGIBLE","Source account is not eligible");
        var recipient=resolveRecipientAccount(context,input.destinationAccountId().toString());
        if(!input.destinationAccountId().equals(recipient.accountId()))throw new ApiProblem(409,"RECIPIENT_CHANGED","Recipient validation failed");
        var preview=api.preview(context,input);
        if(preview==null||!input.sourceAccountId().equals(preview.sourceAccountId())||!input.destinationAccountId().equals(preview.destinationAccountId())
                ||preview.amount()==null||input.amount().compareTo(preview.amount())!=0||!input.currency().equals(preview.currency()))
            throw new ApiProblem(503,"INVALID_BANK_PREVIEW","Bank validation is unavailable");
        if(!preview.sufficientFunds()||source.availableBalance().compareTo(input.amount())<0)throw new ApiProblem(409,"INSUFFICIENT_FUNDS","Insufficient available balance");
        return source;
    }
}
