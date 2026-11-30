package com.minibank.account;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PostingTransaction {
    private final JdbcTemplate jdbc;
    private final OperationRepository operations;
    private final LedgerRepository ledger;
    private final TransferIntentStore intents;
    private final LoanDisbursementStore loanIntents;
    private final DepositFundingStore depositIntents;
    public PostingTransaction(JdbcTemplate jdbc, OperationRepository operations, LedgerRepository ledger, TransferIntentStore intents, LoanDisbursementStore loanIntents,DepositFundingStore depositIntents) { this.jdbc = jdbc; this.operations = operations; this.ledger = ledger; this.intents=intents; this.loanIntents=loanIntents;this.depositIntents=depositIntents; }
    record Locked(UUID id, String subject, UUID customerId, String currency, BigDecimal balance, AccountStatus status, long version) {}
    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 15)
    public OperationResponse execute(PostingCommand command) { return post(command); }
    private OperationResponse post(PostingCommand command) {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        jdbc.execute("SET LOCAL statement_timeout = '10s'");
        var locks = new TreeSet<Long>();
        locks.add(lockKey("operation:" + command.operationId())); locks.add(lockKey("key:" + command.key()));
        locks.add(lockKey("reference:" + command.type() + ":" + command.referenceId()));
        for (long lock : locks) jdbc.queryForList("select pg_advisory_xact_lock(?)", lock);
        var byId = operations.findById(command.operationId());
        var byKey = operations.findByIdempotencyKey(command.key());
        if (byId.isPresent() || byKey.isPresent()) {
            var original = byId.orElseGet(byKey::orElseThrow);
            if (!original.getId().equals(command.operationId()) || !original.getIdempotencyKey().equals(command.key())
                    || !original.getRequestHash().equals(command.hash())) throw AccountProblem.conflict();
            return response(original);
        }
        if (operations.existsByTypeAndReferenceId(command.type(), command.referenceId()))
            throw new AccountProblem(409,"OPERATION_REFERENCE_CONFLICT","Business reference has already been posted");
        var ids = new TreeSet<UUID>(Comparator.comparing(UUID::toString));
        if (command.sourceId() != null) ids.add(command.sourceId());
        if (command.destinationId() != null) ids.add(command.destinationId());
        var accounts = new HashMap<UUID,Locked>();
        for (UUID id : ids) {
            var rows = jdbc.query("select * from accounts where id = ? for update", (r,n) -> new Locked(r.getObject("id",UUID.class),
                    r.getString("owner_subject"), r.getObject("customer_id",UUID.class), r.getString("currency"), r.getBigDecimal("balance"),
                    AccountStatus.valueOf(r.getString("status")), r.getLong("version")), id);
            if (rows.isEmpty()) throw AccountProblem.missing();
            var account = rows.getFirst();
            if (account.status() != AccountStatus.ACTIVE) throw new AccountProblem(409,"ACCOUNT_INACTIVE","Account is not active");
            Money.currency(account.currency());
            accounts.put(id, account);
        }
        BigDecimal sourceBalance = null, destinationBalance = null;
        if (command.sourceId() != null) {
            var source = accounts.get(command.sourceId());
            checkCustomer(source, command.sourceCustomer());
            if ((command.type() == OperationType.TRANSFER || command.type() == OperationType.DEPOSIT_FUNDING)
                    && !source.subject().equals(command.actor())) throw AccountProblem.missing();
            sourceBalance = Money.debit(source.balance(), command.amount());
        }
        if (command.destinationId() != null) {
            var destination = accounts.get(command.destinationId()); checkCustomer(destination, command.destinationCustomer());
            destinationBalance = Money.credit(destination.balance(), command.amount());
        }
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("""
                insert into account_operations(id,idempotency_key,type,status,reference_id,request_hash,caller,actor_subject,
                  source_account_id,destination_account_id,amount,currency,description,source_balance,destination_balance,created_at)
                values (?,?,?,'POSTED',?,?,?,?,?,?,?,?,?,?,?,?)
                """, command.operationId(),command.key(),command.type().name(),command.referenceId(),command.hash(),command.caller(),command.actor(),
                command.sourceId(),command.destinationId(),command.amount(),command.currency(),command.description(),sourceBalance,destinationBalance,Timestamp.from(now));
        if (command.sourceId() != null) {
            update(accounts.get(command.sourceId()), sourceBalance, command.sourceCustomer());
            entry(command, command.sourceId(), Direction.DEBIT, now);
        }
        if (command.destinationId() != null) {
            update(accounts.get(command.destinationId()), destinationBalance, command.destinationCustomer());
            entry(command, command.destinationId(), Direction.CREDIT, now);
        }
        if(command.type()==OperationType.DEPOSIT_FUNDING) {
            UUID liabilityId=UUID.randomUUID();
            jdbc.update("insert into deposit_liabilities(id,application_id,customer_id,owner_subject,source_account_id,funding_operation_id,principal,currency,opened_at) values(?,?,?,?,?,?,?,?,?)",
                    liabilityId,command.referenceId(),command.sourceCustomer(),command.actor(),command.sourceId(),command.operationId(),command.amount(),command.currency(),Timestamp.from(now));
            jdbc.update("insert into deposit_liability_entries(id,operation_id,liability_id,direction,amount,currency,booking_time,description) values(?,?,?,'CREDIT',?,?,?,?)",
                    UUID.randomUUID(),command.operationId(),liabilityId,command.amount(),command.currency(),Timestamp.from(now),command.description());
        }
        // Deferred PostgreSQL consistency constraints are checked at commit before the proxy returns to the controller.
        return response(operations.findById(command.operationId()).orElseThrow());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=15)
    public TransferPostingOutcome executeTransfer(UUID id,String caller) {
        var intent=intents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        try {
            var result=post(intent.command());
            intents.finish(id,"POSTED",null);
            return new TransferPostingOutcome(id,intent.command().referenceId(),"POSTED",null,null,null,result);
        } catch(AccountProblem rejection) {
            // These checks run before the first monetary write. Infrastructure/SQL failures roll back instead.
            if(!Set.of("ACCOUNT_NOT_FOUND","ACCOUNT_INACTIVE","INSUFFICIENT_FUNDS","BALANCE_LIMIT_EXCEEDED","UNSUPPORTED_CURRENCY").contains(rejection.code())) throw rejection;
            intents.finish(id,"REJECTED",rejection);
            return new TransferPostingOutcome(id,intent.command().referenceId(),"REJECTED",rejection.status(),rejection.code(),rejection.getMessage(),null);
        }
    }
    @Transactional
    public TransferPostingOutcome rejectTransfer(UUID id,String caller,AccountProblem rejection) {
        var intent=intents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        var posted=operations.findById(id);
        if(posted.isPresent()) {
            if(!posted.get().getRequestHash().equals(intent.command().hash())) throw AccountProblem.conflict();
            intents.finish(id,"POSTED",null);
            return new TransferPostingOutcome(id,intent.command().referenceId(),"POSTED",null,null,null,response(posted.get()));
        }
        intents.finish(id,"REJECTED",rejection);
        return new TransferPostingOutcome(id,intent.command().referenceId(),"REJECTED",rejection.status(),rejection.code(),rejection.getMessage(),null);
    }
    @Transactional(readOnly=true)
    public TransferPostingOutcome transferOutcome(UUID id,String caller) {
        var intent=intents.find(id).filter(i -> i.command().caller().equals(caller))
                .orElseThrow(() -> new AccountProblem(404,"OPERATION_NOT_FOUND","Posting outcome not found"));
        return outcome(intent);
    }
    private TransferPostingOutcome outcome(TransferIntentStore.Intent intent) {
        return intent.outcome("POSTED".equals(intent.status())?response(operations.findById(intent.command().operationId()).orElseThrow()):null);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=15)
    public LoanDisbursementOutcome executeLoan(UUID id,String caller) {
        var intent=loanIntents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        try {
            var result=post(intent.command());
            loanIntents.finish(id,"POSTED",null);
            return new LoanDisbursementOutcome(id,intent.command().referenceId(),"POSTED",null,null,null,result);
        } catch(AccountProblem rejection) {
            // These checks run before the first monetary write. Infrastructure/SQL failures roll back instead.
            if(!Set.of("ACCOUNT_NOT_FOUND","ACCOUNT_INACTIVE","INSUFFICIENT_FUNDS","BALANCE_LIMIT_EXCEEDED","UNSUPPORTED_CURRENCY").contains(rejection.code())) throw rejection;
            loanIntents.finish(id,"REJECTED",rejection);
            return new LoanDisbursementOutcome(id,intent.command().referenceId(),"REJECTED",rejection.status(),rejection.code(),rejection.getMessage(),null);
        }
    }
    @Transactional
    public LoanDisbursementOutcome rejectLoan(UUID id,String caller,AccountProblem rejection) {
        var intent=loanIntents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        var posted=operations.findById(id);
        if(posted.isPresent()) {
            if(!posted.get().getRequestHash().equals(intent.command().hash())) throw AccountProblem.conflict();
            loanIntents.finish(id,"POSTED",null);
            return new LoanDisbursementOutcome(id,intent.command().referenceId(),"POSTED",null,null,null,response(posted.get()));
        }
        loanIntents.finish(id,"REJECTED",rejection);
        return new LoanDisbursementOutcome(id,intent.command().referenceId(),"REJECTED",rejection.status(),rejection.code(),rejection.getMessage(),null);
    }
    @Transactional(readOnly=true)
    public LoanDisbursementOutcome loanOutcome(UUID id,String caller) {
        var intent=loanIntents.find(id).filter(i -> i.command().caller().equals(caller))
                .orElseThrow(() -> new AccountProblem(404,"OPERATION_NOT_FOUND","Posting outcome not found"));
        return outcome(intent);
    }
    private LoanDisbursementOutcome outcome(LoanDisbursementStore.Intent intent) {
        return intent.outcome("POSTED".equals(intent.status())?response(operations.findById(intent.command().operationId()).orElseThrow()):null);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=15)
    public DepositFundingOutcome executeDeposit(UUID id,String caller) {
        var intent=depositIntents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        try {
            post(intent.command());depositIntents.finish(id,"POSTED",null);return outcome(depositIntents.lock(id,caller));
        } catch(AccountProblem rejection) {
            if(!Set.of("ACCOUNT_NOT_FOUND","ACCOUNT_INACTIVE","INSUFFICIENT_FUNDS","BALANCE_LIMIT_EXCEEDED","UNSUPPORTED_CURRENCY").contains(rejection.code())) throw rejection;
            depositIntents.finish(id,"REJECTED",rejection);return outcome(depositIntents.lock(id,caller));
        }
    }
    @Transactional
    public DepositFundingOutcome rejectDeposit(UUID id,String caller,AccountProblem rejection) {
        var intent=depositIntents.lock(id,caller);
        if(!"AUTHORIZED".equals(intent.status())) return outcome(intent);
        var posted=operations.findById(id);
        if(posted.isPresent()) {
            if(!posted.get().getRequestHash().equals(intent.command().hash())) throw AccountProblem.conflict();
            depositIntents.finish(id,"POSTED",null);
        } else depositIntents.finish(id,"REJECTED",rejection);
        return outcome(depositIntents.lock(id,caller));
    }
    @Transactional(readOnly=true)
    public DepositFundingOutcome depositOutcome(UUID id,String caller) {
        return outcome(depositIntents.find(id).filter(i->i.command().caller().equals(caller))
                .orElseThrow(()->new AccountProblem(404,"OPERATION_NOT_FOUND","Deposit funding outcome not found")));
    }
    private DepositFundingOutcome outcome(DepositFundingStore.Intent intent) {
        if(!"POSTED".equals(intent.status())) return intent.outcome(null,null);
        var operation=response(operations.findById(intent.command().operationId()).orElseThrow());
        var credit=jdbc.query("select l.id liability_id,l.application_id,l.customer_id,l.source_account_id,e.operation_id,e.direction,e.amount,e.currency,e.booking_time from deposit_liabilities l join deposit_liability_entries e on e.liability_id=l.id where l.funding_operation_id=?",
                (r,n)->new LiabilityCreditResponse(r.getObject("liability_id",UUID.class),r.getObject("application_id",UUID.class),r.getObject("customer_id",UUID.class),r.getObject("source_account_id",UUID.class),r.getObject("operation_id",UUID.class),r.getString("direction"),r.getBigDecimal("amount"),r.getString("currency"),r.getTimestamp("booking_time").toInstant()),intent.command().operationId()).stream().findFirst().orElseThrow();
        return intent.outcome(operation,credit);
    }
    private void checkCustomer(Locked account, UUID expected) {
        if (expected == null || (account.customerId() != null && !account.customerId().equals(expected))) throw AccountProblem.missing();
    }
    private void update(Locked account, BigDecimal balance, UUID canonical) {
        int updated = jdbc.update("update accounts set balance=?, customer_id=coalesce(customer_id,?), version=version+1 where id=? and version=?",
                balance,canonical,account.id(),account.version());
        if (updated != 1) throw new AccountProblem(409,"ACCOUNT_VERSION_CONFLICT","Account changed; retry the same operation");
    }
    private void entry(PostingCommand c, UUID account, Direction direction, Instant time) {
        jdbc.update("insert into ledger_entries(id,operation_id,account_id,direction,amount,currency,booking_time,description) values(?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),c.operationId(),account,direction.name(),c.amount(),c.currency(),Timestamp.from(time),c.description());
    }
    static long lockKey(String text) {
        try { return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))).getLong(); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    OperationResponse response(AccountOperation operation) {
        return new OperationResponse(operation.getId(), operation.getReferenceId(), operation.getType(), operation.getStatus(),
                operation.getSourceBalance(),operation.getDestinationBalance(),operation.getCreatedAt(),
                ledger.findByOperationIdOrderById(operation.getId()).stream().map(LedgerEntryResponse::from).toList());
    }
    @Transactional(readOnly = true)
    public OperationResponse read(UUID id, String caller) {
        var operation = operations.findById(id).filter(o -> o.getCaller().equals(caller)).orElseThrow(
                () -> new AccountProblem(404,"OPERATION_NOT_FOUND","Operation not found"));
        return response(operation);
    }
}
