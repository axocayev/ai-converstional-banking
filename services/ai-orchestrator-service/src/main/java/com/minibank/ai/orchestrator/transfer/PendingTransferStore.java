package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import java.time.*;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Component;
import com.minibank.foundation.ApiProblem;
import com.minibank.ai.BankingContracts.*;

@Component
public class PendingTransferStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public PendingTransferStore(JdbcTemplate jdbc){this(jdbc,Clock.systemUTC());}
    PendingTransferStore(JdbcTemplate jdbc,Clock clock){
        this.jdbc=jdbc;this.clock=clock;
        tx=new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
    }
    private static final RowMapper<PendingTransfer> ROW=(r,n)->new PendingTransfer(r.getObject("id",UUID.class),r.getObject("session_id",UUID.class),
            r.getString("actor_subject"),r.getObject("customer_id",UUID.class),r.getObject("source_account_id",UUID.class),r.getObject("destination_account_id",UUID.class),
            r.getBigDecimal("amount"),r.getString("currency"),r.getString("reference"),r.getString("idempotency_key"),r.getTimestamp("expires_at").toInstant(),
            r.getString("status"),r.getString("source_mask"),r.getString("destination_mask"),r.getObject("transfer_id",UUID.class),r.getObject("operation_id",UUID.class),
            r.getString("receipt_reference"),r.getString("failure_code"),r.getObject("lease_id",UUID.class));
    public PendingTransfer get(UUID id,String subject,UUID customer){
        expire(subject,customer);
        return jdbc.query("select * from ai_pending_transfers where id=? and actor_subject=? and customer_id=?",ROW,id,subject,customer)
                .stream().findFirst().orElseThrow(()->new ApiProblem(404,"ACTION_NOT_FOUND","Transfer action not found"));
    }
    public List<PendingTransfer> list(UUID session,String subject,UUID customer){
        requireSession(session,subject,customer,false);expire(subject,customer);
        return jdbc.query("select * from ai_pending_transfers where session_id=? and actor_subject=? and customer_id=? order by created_at desc limit 20",ROW,session,subject,customer);
    }
    public PendingTransfer prepare(UUID session,String subject,UUID customer,TransferInput input,String reference,String sourceMask,String destinationMask){
        return tx.execute(t->{
            requireSession(session,subject,customer,true);
            // The session lock serializes attempts. Only an action that can never move funds may be prepared again.
            int attempt=0;String fingerprint;
            while(true){
                fingerprint=fingerprint(input,reference,attempt++);
                var previous=jdbc.query("select * from ai_pending_transfers where session_id=? and preparation_key=?",ROW,session,fingerprint);
                if(previous.isEmpty())break;
                var current=get(previous.getFirst().id(),subject,customer);
                if(!Set.of("CANCELLED","EXPIRED").contains(current.status()))return current;
            }
            Instant now=clock.instant();
            var superseded=jdbc.queryForList("select id from ai_pending_transfers where session_id=? and status='PREPARED'",UUID.class,session);
            for(UUID old:superseded){
                int cancelled=jdbc.update("update ai_pending_transfers set status='CANCELLED',updated_at=?,version=version+1 where id=? and status='PREPARED'",Timestamp.from(now),old);
                if(cancelled==1)audit(old,subject,"SUPERSEDED");
            }
            UUID id=UUID.randomUUID();
            jdbc.update("insert into ai_pending_transfers(id,session_id,actor_subject,customer_id,source_account_id,destination_account_id,amount,currency,reference,idempotency_key,status,created_at,expires_at,updated_at,source_mask,destination_mask,preparation_key) values(?,?,?,?,?,?,?,?,?,?,'PREPARED',?,?,?,?,?,?)",
                    id,session,subject,customer,input.sourceAccountId(),input.destinationAccountId(),input.amount().setScale(2),input.currency(),reference,"ai-transfer:"+id,
                    Timestamp.from(now),Timestamp.from(now.plusSeconds(300)),Timestamp.from(now),mask(sourceMask),mask(destinationMask),fingerprint);
            audit(id,subject,"PREPARED");return get(id,subject,customer);
        });
    }
    public Optional<PendingTransfer> claim(PendingTransfer pending){
        return tx.execute(t->{
            Instant now=clock.instant();UUID lease=UUID.randomUUID();
            int changed=jdbc.update("update ai_pending_transfers set status='PROCESSING',lease_id=?,lease_until=?,updated_at=?,version=version+1 where id=? and actor_subject=? and customer_id=? and ((status='PREPARED' and expires_at>?) or (status in ('PROCESSING','UNKNOWN') and (lease_until is null or lease_until<=?)))",
                    lease,Timestamp.from(now.plusSeconds(60)),Timestamp.from(now),pending.id(),pending.userId(),pending.customerId(),Timestamp.from(now),Timestamp.from(now));
            if(changed==0)return Optional.empty();
            audit(pending.id(),pending.userId(),"CONFIRMED");return Optional.of(get(pending.id(),pending.userId(),pending.customerId()));
        });
    }
    public void record(PendingTransfer pending,TransferReceipt receipt){
        if(!pending.matches(receipt))throw new IllegalStateException("Bank receipt does not match prepared transfer");
        tx.executeWithoutResult(t->{
            String status=receipt.status().equals("PENDING")?"PROCESSING":receipt.status();
            // Reconciliation is read-only at the bank and may safely finalize an active lease.
            int changed=jdbc.update("update ai_pending_transfers set status=?,transfer_id=?,operation_id=?,receipt_reference=?,failure_code=?,updated_at=?,version=version+1 where id=? and status in ('PROCESSING','UNKNOWN') and (transfer_id is null or transfer_id=?) and (operation_id is null or operation_id=?)",
                    status,receipt.id(),receipt.operationId(),receipt.reference(),receipt.failureCode(),Timestamp.from(clock.instant()),pending.id(),receipt.id(),receipt.operationId());
            if(changed==1)audit(pending.id(),pending.userId(),status);
        });
    }
    public void release(PendingTransfer pending,boolean uncertain){
        jdbc.update("update ai_pending_transfers set status=?,lease_id=null,lease_until=null,updated_at=?,version=version+1 where id=? and lease_id=? and status in ('PROCESSING','UNKNOWN')",
                uncertain?"UNKNOWN":"PROCESSING",Timestamp.from(clock.instant()),pending.id(),pending.leaseId());
    }
    public PendingTransfer cancel(UUID id,String subject,UUID customer){
        return tx.execute(t->{
            var pending=get(id,subject,customer);
            int changed=jdbc.update("update ai_pending_transfers set status='CANCELLED',updated_at=?,version=version+1 where id=? and status='PREPARED'",Timestamp.from(clock.instant()),id);
            if(changed==1)audit(id,subject,"CANCELLED");
            var current=get(id,subject,customer);
            if(!Set.of("CANCELLED","EXPIRED").contains(current.status()))throw new ApiProblem(409,"ACTION_ALREADY_CONFIRMED","A confirmed transfer cannot be cancelled");
            return current;
        });
    }
    private void expire(String subject,UUID customer){
        jdbc.update("update ai_pending_transfers set status='EXPIRED',updated_at=?,version=version+1 where actor_subject=? and customer_id=? and status='PREPARED' and expires_at<=?",
                Timestamp.from(clock.instant()),subject,customer,Timestamp.from(clock.instant()));
    }
    private void requireSession(UUID id,String subject,UUID customer,boolean lock){
        if(jdbc.queryForList("select id from ai_graph_sessions where id=? and authenticated_subject=? and customer_id=?"+(lock?" for update":""),id,subject,customer).isEmpty())
            throw new ApiProblem(404,"AI_SESSION_NOT_FOUND","Conversation not found");
    }
    private void audit(UUID id,String subject,String outcome){jdbc.update("insert into ai_transfer_action_audit(id,action_id,actor_subject,outcome,occurred_at) values(?,?,?,?,?)",UUID.randomUUID(),id,subject,outcome,Timestamp.from(clock.instant()));}
    static String mask(String value){return value!=null&&value.matches("\\*{4}( [A-Za-z0-9]{1,4})?")?value:"****";}
    private static String fingerprint(TransferInput input,String reference,int attempt){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((input.sourceAccountId()+"|"+input.destinationAccountId()+"|"+input.amount().setScale(2)+"|"+input.currency()+"|"+reference+(attempt==0?"":"|attempt:"+attempt)).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
}
