package com.minibank.card;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
@Component
public class CardAudit {
    private final JdbcTemplate jdbc;
    public CardAudit(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    void record(UUID orderId,UUID cardId,String action,String actor,String reason) {
        jdbc.update("insert into card_audit(id,order_id,card_id,action,actor,reason,occurred_at) values(?,?,?,?,?,?,?)",
                UUID.randomUUID(),orderId,cardId,action,actor,reason,java.sql.Timestamp.from(Instant.now()));
    }
}
