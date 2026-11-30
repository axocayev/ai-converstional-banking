package com.minibank.transfer;

import java.math.BigDecimal;
import java.util.*;
import com.minibank.foundation.*;
import com.minibank.security.StaffScope;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
@Service
public class TransferService {
    private final TransferRepository transfers;private final CustomerAccess customers;private final AccountOwnershipClient ownership;
    private final TransferTransactions transactions;private final TransferProcessor processor;
    public TransferService(TransferRepository transfers,CustomerAccess customers,AccountOwnershipClient ownership,TransferTransactions transactions,TransferProcessor processor) {
        this.transfers=transfers;this.customers=customers;this.ownership=ownership;this.transactions=transactions;this.processor=processor;
    }
    private UUID owner(Jwt user) { UUID customer=customers.requireCustomer(user);transfers.bindLegacyOwnership(user.getSubject(),customer);return customer; }
    @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review')")
    public Page<TransferResponse> staff(UUID customerId,int page,int size,Jwt user) {
        StaffScope.require(user,customerId);
        if(page<0||size<1||size>50) throw new TransferProblem(400,"INVALID_PAGE","Invalid page");
        return transfers.findByCustomerId(customerId,PageRequest.of(page,size,Sort.by(Sort.Direction.DESC,"createdAt","id"))).map(TransferResponse::from);
    }
    public List<TransferResponse> list(Jwt user) { return transfers.findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(user.getSubject(),owner(user)).stream().map(TransferResponse::from).toList(); }
    public TransferResponse get(UUID id,Jwt user) { return TransferResponse.from(transfers.findByIdAndOwnerSubjectAndCustomerId(id,user.getSubject(),owner(user)).orElseThrow(TransferProblem::missing)); }
    public TransferResponse byKey(String key,Jwt user) {
        UUID customer=owner(user);
        var transfer=transfers.findByOwnerSubjectAndIdempotencyKey(user.getSubject(),key).orElseThrow(TransferProblem::missing);
        if(!customer.equals(transfer.getCustomerId())) throw TransferProblem.missing();
        return TransferResponse.from(transfer);
    }
    public TransferResponse byOperation(UUID operationId,Jwt user) {
        return TransferResponse.from(transfers.findByOperationIdAndOwnerSubjectAndCustomerId(operationId,user.getSubject(),owner(user)).orElseThrow(TransferProblem::missing));
    }
    public TransferResponse create(CreateTransferRequest request,String key,Jwt user) {
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("legacy:")) throw new TransferProblem(400,"INVALID_IDEMPOTENCY_KEY","A non-reserved Idempotency-Key of 1–128 ASCII letters, digits, dot, underscore, colon or hyphen is required");
        UUID customer=owner(user);
        var prior=transfers.findByOwnerSubjectAndIdempotencyKey(user.getSubject(),key);
        TransferResponse transfer;
        if(prior.isPresent()) {
            TransferTransactions.requireSame(prior.get(),request,customer);
            transfer=TransferResponse.from(prior.get());
        } else {
            validate(request);
            ownership.requireOwned(request.sourceAccountId());
            // prepare rechecks the key under a database lock if another request won the race.
            transfer=transactions.prepare(request,key,user.getSubject(),customer);
        }
        if(transfer.status()==TransferStatus.PENDING) processor.advance(transfer.id(),user.getTokenValue());
        return get(transfer.id(),user);
    }
    static void validate(CreateTransferRequest request) {
        if(request.sourceAccountId().equals(request.destinationAccountId())) throw new TransferProblem(400,"INVALID_ACCOUNTS","Source and destination must differ");
        if(!"AZN".equals(request.currency())) throw new TransferProblem(422,"UNSUPPORTED_CURRENCY","Only AZN transfers are supported");
        if(request.amount()==null || request.amount().signum()<=0 || request.amount().scale()>2 || request.amount().compareTo(new BigDecimal("99999999999999999.99"))>0)
            throw new TransferProblem(400,"INVALID_AMOUNT","Amount must be positive with at most two decimal places and 17 integer digits");
    }
}
