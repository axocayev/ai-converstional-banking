package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.security.AccessPolicy;
import com.minibank.foundation.ApiProblem;
import com.minibank.ai.TransferAction;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;

/** Not a model tool. Only the authenticated confirmation controller can initiate execution. */
@Service
@ConditionalOnProperty(name="AI_BANKING_TOOLS_ENABLED",havingValue="true")
public class ConfirmedTransferService {
    private final PendingTransferStore store;private final BankingApiClient api;
    private final CustomerContextResolver identities;private final TransferBankingChecks checks;private final TransferAuthenticationPolicy authentication;
    public ConfirmedTransferService(PendingTransferStore store,BankingApiClient api,TransferAuthenticationPolicy authentication){
        this.store=store;this.api=api;this.identities=new CustomerContextResolver(api);this.checks=new TransferBankingChecks(api);this.authentication=authentication;
    }
    CustomerContext context(Jwt user,String trace){
        if(user==null||!AccessPolicy.permit(user,"CUSTOMER","transfers:create"))throw new ApiProblem(403,"TRANSFER_DENIED","Transfer permission and scope required");
        return identities.resolve(user,trace);
    }
    public TransferAction executeConfirmedTransfer(UUID actionId,Jwt user,String trace){
        var context=context(user,trace);var pending=store.get(actionId,user.getSubject(),context.customerId());
        if(pending.terminal())return pending.view();
        authentication.require(user,pending.amount());
        if(pending.status().equals("PREPARED"))checks.validateTransfer(context,pending.input());
        else {
            pending=reconcile(pending,context);
            if(pending.terminal())return pending.view();
            checks.validateTransfer(context,pending.input());
        }
        var claimed=store.claim(pending);
        if(claimed.isEmpty())return store.get(actionId,user.getSubject(),context.customerId()).view();
        var work=claimed.get();boolean uncertain=true;
        try {
            // Every attempt uses precisely the immutable payload and key; a restarted process cannot create a new operation.
            var receipt=api.executeTransfer(context,work.input(),work.idempotencyKey());
            store.record(work,receipt);uncertain=false;
        } catch(RuntimeException unconfirmed){
            // An HTTP error, including a 4xx, is not an authoritative financial outcome.
            var current=reconcile(work,context);uncertain=!current.terminal()&&current.transferId()==null;
        } finally {store.release(work,uncertain);}
        return store.get(actionId,user.getSubject(),context.customerId()).view();
    }
    public TransferAction get(UUID actionId,Jwt user,String trace){
        var context=context(user,trace);var pending=store.get(actionId,user.getSubject(),context.customerId());
        return (pending.terminal()||pending.status().equals("PREPARED")?pending:reconcile(pending,context)).view();
    }
    public List<TransferAction> list(UUID session,Jwt user,String trace){
        var context=context(user,trace);return store.list(session,user.getSubject(),context.customerId()).stream().map(PendingTransfer::view).toList();
    }
    public TransferAction cancel(UUID actionId,Jwt user,String trace){
        var context=context(user,trace);return store.cancel(actionId,user.getSubject(),context.customerId()).view();
    }
    private PendingTransfer reconcile(PendingTransfer pending,CustomerContext context){
        try {api.findTransfer(context,pending.idempotencyKey(),pending.operationId()).ifPresent(receipt->store.record(pending,receipt));}
        catch(RuntimeException unavailable){/* Preserve uncertainty. Never infer failure or create another key. */}
        return store.get(pending.id(),pending.userId(),pending.customerId());
    }
}
