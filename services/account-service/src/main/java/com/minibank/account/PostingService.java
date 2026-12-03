package com.minibank.account;

import java.math.BigDecimal;
import java.util.UUID;
import com.minibank.foundation.CustomerIdentityResolver;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/** Authorizes and resolves identities before acquiring financial database locks. */
@Service
public class PostingService {
    private final AccountRepository accounts;
    private final CustomerIdentityResolver identities;
    private final DelegatedCustomer delegation;
    private final PostingTransaction transaction;
    private final TransferIntentStore intents;
    private final LoanDisbursementStore loanIntents;
    private final DepositFundingStore depositIntents;
    public PostingService(AccountRepository accounts, CustomerIdentityResolver identities, DelegatedCustomer delegation, PostingTransaction transaction, TransferIntentStore intents, LoanDisbursementStore loanIntents,DepositFundingStore depositIntents) {
        this.accounts = accounts; this.identities = identities; this.delegation = delegation; this.transaction = transaction; this.intents=intents; this.loanIntents=loanIntents;this.depositIntents=depositIntents;
    }
    public OperationResponse transfer(TransferPostingRequest request, String key, Jwt service, String proof) {
        if (request.sourceAccountId().equals(request.destinationAccountId())) throw new AccountProblem(400,"INVALID_ACCOUNTS","Source and destination must differ");
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("dev-funding:") || key.startsWith("migration-opening:")) throw new AccountProblem(400,"INVALID_IDEMPOTENCY_KEY","Invalid posting key");
        Money.currency(request.currency()); var amount=Money.amount(request.amount()); String caller=service.getClaimAsString("azp");
        var existing=intents.find(request.operationId());
        if(existing.isEmpty()) {
            // Only a validated customer proof can create a new durable authorization. No token is retained.
            var owner=delegation.require(proof,"transfers:create"); var source=account(request.sourceAccountId());
            if(!source.ownerSubject().equals(owner.subject()) || (source.getCustomerId()!=null && !source.getCustomerId().equals(owner.customerId()))) throw AccountProblem.missing();
            UUID recipient=null; AccountProblem rejected=null;
            try { recipient=identities.resolve(account(request.destinationAccountId()).ownerSubject()); }
            catch(com.minibank.foundation.ApiProblem problem) {
                if(problem.status()!=403 && problem.status()!=404) throw problem;
                rejected=new AccountProblem(problem.status(),problem.code(),problem.getMessage());
            }
            var command=new PostingCommand(request.operationId(),key,request.transferId(),OperationType.TRANSFER,request.sourceAccountId(),request.destinationAccountId(),
                    amount,request.currency(),request.description().strip(),caller,owner.subject(),owner.customerId(),recipient);
            intents.authorize(command,rejected);
        } else {
            var original=existing.get().command();
            var requested=new PostingCommand(request.operationId(),key,request.transferId(),OperationType.TRANSFER,request.sourceAccountId(),request.destinationAccountId(),
                    amount,request.currency(),request.description().strip(),caller,original.actor(),original.sourceCustomer(),original.destinationCustomer());
            TransferIntentStore.requireMatch(existing.get(),requested);
            if(proof!=null) {
                var owner=delegation.require(proof,"transfers:create");
                if(!owner.subject().equals(original.actor())) throw AccountProblem.missing();
            }
        }
        var state=transaction.transferOutcome(request.operationId(),caller);
        if("AUTHORIZED".equals(state.status())) {
            // Revalidate customer eligibility outside financial row locks. Stored authorization fixes both owners.
            var original=intents.find(request.operationId()).orElseThrow().command();
            try {
                if(!identities.resolve(original.actor()).equals(original.sourceCustomer()) ||
                        !identities.resolve(account(original.destinationId()).ownerSubject()).equals(original.destinationCustomer())) throw AccountProblem.missing();
            } catch(com.minibank.foundation.ApiProblem problem) {
                if(problem.status()!=403 && problem.status()!=404) throw problem;
                return result(transaction.rejectTransfer(request.operationId(),caller,new AccountProblem(problem.status(),problem.code(),problem.getMessage())));
            }
            state=transaction.executeTransfer(request.operationId(),caller);
        }
        return result(state);
    }
    /** Durably refuses a transfer that never received customer authorization. An existing authorization or outcome always wins. */
    public TransferPostingOutcome expireTransfer(TransferPostingRequest request,String key,Jwt service) {
        if(request.sourceAccountId().equals(request.destinationAccountId())) throw new AccountProblem(400,"INVALID_ACCOUNTS","Source and destination must differ");
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("dev-funding:") || key.startsWith("migration-opening:")) throw new AccountProblem(400,"INVALID_IDEMPOTENCY_KEY","Invalid posting key");
        Money.currency(request.currency());var amount=Money.amount(request.amount());String caller=service.getClaimAsString("azp");
        if(intents.find(request.operationId()).isEmpty()) {
            var source=account(request.sourceAccountId());
            UUID customer=source.getCustomerId()!=null?source.getCustomerId():identities.resolve(source.ownerSubject());
            // authorize() takes the same locks as a customer authorization, so exactly one of them is recorded.
            intents.authorize(new PostingCommand(request.operationId(),key,request.transferId(),OperationType.TRANSFER,request.sourceAccountId(),request.destinationAccountId(),
                    amount,request.currency(),request.description().strip(),caller,source.ownerSubject(),customer,null),
                    new AccountProblem(409,"AUTHORIZATION_EXPIRED","Transfer was not authorized in time"));
        }
        return transaction.transferOutcome(request.operationId(),caller);
    }
    private OperationResponse result(TransferPostingOutcome outcome) {
        if("REJECTED".equals(outcome.status())) throw new AccountProblem(outcome.errorStatus(),outcome.errorCode(),outcome.errorMessage());
        return outcome.operation();
    }
    public OperationResponse loan(LoanDisbursementRequest request, String key, Jwt service) {
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("dev-funding:") || key.startsWith("migration-opening:")) throw new AccountProblem(400,"INVALID_IDEMPOTENCY_KEY","Invalid posting key");
        Money.currency(request.currency());var amount=Money.amount(request.amount());String caller=service.getClaimAsString("azp");
        var existing=loanIntents.find(request.operationId());
        if(existing.isEmpty()) {
            UUID owner=null;AccountProblem rejected=null;
            try { owner=identities.resolve(account(request.accountId()).ownerSubject()); }
            catch(com.minibank.foundation.ApiProblem problem) {
                if(problem.status()!=403 && problem.status()!=404) throw problem;
                rejected=new AccountProblem(problem.status(),problem.code(),problem.getMessage());
            }
            var command=new PostingCommand(request.operationId(),key,request.loanId(),OperationType.LOAN_DISBURSEMENT,null,request.accountId(),amount,request.currency(),
                    request.description().strip(),caller,"service:"+caller,null,owner);
            loanIntents.authorize(command,rejected);
        } else {
            var command=new PostingCommand(request.operationId(),key,request.loanId(),OperationType.LOAN_DISBURSEMENT,null,request.accountId(),amount,request.currency(),
                    request.description().strip(),caller,"service:"+caller,null,existing.get().command().destinationCustomer());
            LoanDisbursementStore.requireMatch(existing.get(),command);
        }
        var state=transaction.loanOutcome(request.operationId(),caller);
        if("AUTHORIZED".equals(state.status())) {
            var original=loanIntents.find(request.operationId()).orElseThrow().command();
            try {
                if(!identities.resolve(account(original.destinationId()).ownerSubject()).equals(original.destinationCustomer())) throw AccountProblem.missing();
            } catch(com.minibank.foundation.ApiProblem problem) {
                if(problem.status()!=403 && problem.status()!=404) throw problem;
                return loanResult(transaction.rejectLoan(request.operationId(),caller,new AccountProblem(problem.status(),problem.code(),problem.getMessage())));
            }
            state=transaction.executeLoan(request.operationId(),caller);
        }
        return loanResult(state);
    }
    private OperationResponse loanResult(LoanDisbursementOutcome outcome) {
        if("REJECTED".equals(outcome.status())) throw new AccountProblem(outcome.errorStatus(),outcome.errorCode(),outcome.errorMessage());
        return outcome.operation();
    }
    public OperationResponse deposit(DepositFundingRequest request, String key, Jwt service, String proof) {
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("dev-funding:") || key.startsWith("migration-opening:")) throw new AccountProblem(400,"INVALID_IDEMPOTENCY_KEY","Invalid posting key");
        Money.currency(request.currency());var amount=Money.amount(request.amount());String caller=service.getClaimAsString("azp");
        var existing=depositIntents.find(request.operationId());
        if(existing.isEmpty()) {
            var owner=delegation.require(proof,"deposits:open");var source=account(request.accountId());
            if(!source.ownerSubject().equals(owner.subject()) || (source.getCustomerId()!=null && !source.getCustomerId().equals(owner.customerId()))) throw AccountProblem.missing();
            depositIntents.authorize(new PostingCommand(request.operationId(),key,request.depositId(),OperationType.DEPOSIT_FUNDING,request.accountId(),null,
                    amount,request.currency(),request.description().strip(),caller,owner.subject(),owner.customerId(),null),null);
        } else {
            var original=existing.get().command();
            DepositFundingStore.requireMatch(existing.get(),new PostingCommand(request.operationId(),key,request.depositId(),OperationType.DEPOSIT_FUNDING,request.accountId(),null,
                    amount,request.currency(),request.description().strip(),caller,original.actor(),original.sourceCustomer(),null));
            if(proof!=null && !delegation.require(proof,"deposits:open").subject().equals(original.actor())) throw AccountProblem.missing();
        }
        var state=transaction.depositOutcome(request.operationId(),caller);
        if("AUTHORIZED".equals(state.status())) {
            var original=depositIntents.find(request.operationId()).orElseThrow().command();
            try { if(!identities.resolve(original.actor()).equals(original.sourceCustomer())) throw AccountProblem.missing(); }
            catch(com.minibank.foundation.ApiProblem problem) {
                if(problem.status()!=403 && problem.status()!=404) throw problem;
                state=transaction.rejectDeposit(request.operationId(),caller,new AccountProblem(problem.status(),problem.code(),problem.getMessage()));
            }
            if("AUTHORIZED".equals(state.status())) state=transaction.executeDeposit(request.operationId(),caller);
        }
        if("REJECTED".equals(state.status())) throw new AccountProblem(state.errorStatus(),state.errorCode(),state.errorMessage());
        return state.operation();
    }
    Account firstForDevelopment(String subject) {
        return accounts.findFirstByOwnerSubjectOrderByCreatedAtAscIdAsc(subject).orElseThrow(
                () -> new IllegalStateException("Open a development account through the customer API before funding"));
    }
    Account account(UUID id) { return accounts.findById(id).orElseThrow(AccountProblem::missing); }
    private OperationResponse post(UUID id,String key,UUID reference,OperationType type,UUID source,UUID destination,BigDecimal amount,
                                    String currency,String description,String caller,String actor,UUID sourceCustomer,UUID destinationCustomer) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("dev-funding:") || key.startsWith("migration-opening:"))
            throw new AccountProblem(400,"INVALID_IDEMPOTENCY_KEY","A valid non-reserved idempotency key is required");
        Money.currency(currency);
        return transaction.execute(new PostingCommand(id,key,reference,type,source,destination,Money.amount(amount),currency,description.strip(),
                caller,actor,sourceCustomer,destinationCustomer));
    }
}
