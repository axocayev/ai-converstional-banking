package com.minibank.transfer;

import java.util.UUID;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
@Component @ConditionalOnProperty(name="minibank.transfers.rabbit-enabled",havingValue="true",matchIfMissing=true)
public class TransferOutboxPublisher {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final TransferEventSender sender;
    public TransferOutboxPublisher(JdbcTemplate jdbc,TransactionTemplate transactions,TransferEventSender sender) { this.jdbc=jdbc; this.transactions=transactions; this.sender=sender; }
    @Scheduled(fixedDelayString="${minibank.transfers.outbox-delay-ms:2000}",initialDelayString="${minibank.transfers.outbox-delay-ms:2000}")
    public void publish() { for(int i=0;i<20;i++) if(!publishOne()) break; }
    public boolean publishOne() {
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            var rows=jdbc.queryForList("""
                select e.* from transfer_outbox e where e.published_at is null and e.next_attempt_at<=?
                order by e.created_at,e.id limit 1 for update skip locked
                """,Timestamp.from(Instant.now()));
            if(rows.isEmpty()) return false;
            var row=rows.getFirst(); UUID id=(UUID)row.get("id");
            try {
                sender.send(id,"TransferCompleted","transfer.completed",(String)row.get("payload"),(String)row.get("correlation_id"));
                jdbc.update("update transfer_outbox set published_at=?,attempts=attempts+1,last_error=null where id=?",Timestamp.from(Instant.now()),id);
            } catch(Exception failure) {
                if(failure instanceof InterruptedException) Thread.currentThread().interrupt();
                int attempts=((Number)row.get("attempts")).intValue()+1;
                long delay=Math.min(300,1L<<Math.min(attempts,8));
                jdbc.update("update transfer_outbox set attempts=?,next_attempt_at=?,last_error=? where id=?",attempts,Timestamp.from(Instant.now().plusSeconds(delay)),failure.getClass().getSimpleName(),id);
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Transfer event delivery deferred eventId={} failureType={}",id,failure.getClass().getSimpleName());
            }
            return true;
        }));
    }
}
