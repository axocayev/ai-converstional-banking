package com.minibank.card;

import java.util.UUID;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
@Component @ConditionalOnProperty(name="minibank.cards.rabbit-enabled",havingValue="true",matchIfMissing=true)
public class CardOutboxPublisher {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final CardEventSender sender;
    public CardOutboxPublisher(JdbcTemplate jdbc,TransactionTemplate transactions,CardEventSender sender) { this.jdbc=jdbc; this.transactions=transactions; this.sender=sender; }
    @Scheduled(fixedDelayString="${minibank.cards.outbox-delay-ms:2000}",initialDelayString="${minibank.cards.outbox-delay-ms:2000}")
    public void publish() { for(int i=0;i<20;i++) if(!publishOne()) break; }
    public boolean publishOne() {
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            var rows=jdbc.queryForList("""
                select e.* from card_outbox e where e.published_at is null and e.next_attempt_at<=?
                and not exists(select 1 from card_outbox prior where prior.aggregate_id=e.aggregate_id
                  and prior.event_index<e.event_index and prior.published_at is null)
                order by e.created_at,e.id limit 1 for update skip locked
                """,Timestamp.from(Instant.now()));
            if(rows.isEmpty()) return false;
            var row=rows.getFirst(); UUID id=(UUID)row.get("id");
            try {
                sender.send(id,(String)row.get("event_type"),(String)row.get("routing_key"),(String)row.get("payload"),(String)row.get("correlation_id"));
                jdbc.update("update card_outbox set published_at=?,attempts=attempts+1,last_error=null where id=?",Timestamp.from(Instant.now()),id);
            } catch(Exception failure) {
                if(failure instanceof InterruptedException) Thread.currentThread().interrupt();
                int attempts=((Number)row.get("attempts")).intValue()+1;
                long delay=Math.min(300,1L<<Math.min(attempts,8));
                jdbc.update("update card_outbox set attempts=?,next_attempt_at=?,last_error=? where id=?",attempts,Timestamp.from(Instant.now().plusSeconds(delay)),failure.getClass().getSimpleName(),id);
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Card event delivery deferred eventId={} failureType={}",id,failure.getClass().getSimpleName());
            }
            return true;
        }));
    }
}
