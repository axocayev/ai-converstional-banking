package com.minibank.account;

import java.util.*;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class TransferIntentStore {
    record Intent(PostingCommand command, String status, Integer errorStatus, String errorCode, String errorMessage) {
        TransferPostingOutcome outcome(OperationResponse operation) { return new TransferPostingOutcome(command.operationId(),command.referenceId(),status,errorStatus,errorCode,errorMessage,operation); }
    }
    private final JdbcTemplate jdbc;
    public TransferIntentStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    Optional<Intent> find(UUID id) { return select(id,false); }
    Intent lock(UUID id,String caller) {
        return select(id,true).filter(i -> i.command().caller().equals(caller)).orElseThrow(() -> new AccountProblem(404,"OPERATION_NOT_FOUND","Transfer outcome not found"));
    }
    private Optional<Intent> select(UUID id,boolean lock) {
        return jdbc.query("select * from transfer_posting_intents where operation_id=?"+(lock?" for update":""),(r,n) -> {
            var command=new PostingCommand(id,r.getString("idempotency_key"),r.getObject("transfer_id",UUID.class),OperationType.TRANSFER,
                    r.getObject("source_account_id",UUID.class),r.getObject("destination_account_id",UUID.class),r.getBigDecimal("amount"),r.getString("currency"),r.getString("description"),
                    r.getString("caller"),r.getString("actor_subject"),r.getObject("source_customer_id",UUID.class),r.getObject("destination_customer_id",UUID.class));
            return new Intent(command,r.getString("status"),(Integer)r.getObject("error_status"),r.getString("error_code"),r.getString("error_message"));
        },id).stream().findFirst();
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void authorize(PostingCommand c,AccountProblem rejection) {
        var locks=new TreeSet<Long>();
        locks.add(PostingTransaction.lockKey("operation:"+c.operationId())); locks.add(PostingTransaction.lockKey("key:"+c.key()));
        locks.add(PostingTransaction.lockKey("reference:"+c.type()+":"+c.referenceId()));
        for(long lock:locks) jdbc.queryForList("select pg_advisory_xact_lock(?)",lock);
        var existing=find(c.operationId());
        if(existing.isPresent()) { requireMatch(existing.get(),c); return; }
        if(jdbc.queryForObject("select count(*) from transfer_posting_intents where idempotency_key=?",Integer.class,c.key())>0) throw AccountProblem.conflict();
        if(jdbc.queryForObject("select count(*) from transfer_posting_intents where transfer_id=?",Integer.class,c.referenceId())>0)
            throw new AccountProblem(409,"OPERATION_REFERENCE_CONFLICT","Business reference has already been authorized");
        jdbc.update("""
            insert into transfer_posting_intents(operation_id,transfer_id,idempotency_key,request_hash,caller,actor_subject,
              source_account_id,destination_account_id,source_customer_id,destination_customer_id,amount,currency,description,
              status,error_status,error_code,error_message,authorized_at,finalized_at)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,c.operationId(),c.referenceId(),c.key(),c.hash(),c.caller(),c.actor(),c.sourceId(),c.destinationId(),c.sourceCustomer(),c.destinationCustomer(),c.amount(),c.currency(),c.description(),
                rejection==null?"AUTHORIZED":"REJECTED",rejection==null?null:rejection.status(),rejection==null?null:rejection.code(),rejection==null?null:rejection.getMessage(),
                Timestamp.from(Instant.now()),rejection==null?null:Timestamp.from(Instant.now()));
    }
    static void requireMatch(Intent original,PostingCommand request) {
        if(!original.command().key().equals(request.key()) || !original.command().hash().equals(request.hash())) throw AccountProblem.conflict();
    }
    void finish(UUID id,String status,AccountProblem problem) {
        jdbc.update("update transfer_posting_intents set status=?,error_status=?,error_code=?,error_message=?,finalized_at=? where operation_id=?",
                status,problem==null?null:problem.status(),problem==null?null:problem.code(),problem==null?null:problem.getMessage(),Timestamp.from(Instant.now()),id);
    }
}
