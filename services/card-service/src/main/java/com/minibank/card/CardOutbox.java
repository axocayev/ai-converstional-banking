package com.minibank.card;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
@Component
public class CardOutbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    public CardOutbox(JdbcTemplate jdbc,ObjectMapper mapper) { this.jdbc=jdbc; this.mapper=mapper; }
    void ordered(CardOrder order) {
        UUID id=UUID.randomUUID(); Instant now=Instant.now();
        append(id,order.getId(),1,"CardOrdered","card.ordered",now,new CardEvents.CardOrdered(id,"CardOrdered",1,now,order.getId(),order.getCustomerId(),order.getAccountId(),order.getProductId()));
    }
    void issued(CardOrder order,Card card) {
        UUID id=UUID.randomUUID(); Instant now=Instant.now();
        append(id,order.getId(),2,"CardIssued","card.issued",now,new CardEvents.CardIssued(id,"CardIssued",1,now,order.getId(),card.getId(),order.getCustomerId(),order.getAccountId(),order.getProductId()));
    }
    private void append(UUID id,UUID aggregate,int index,String type,String route,Instant now,Object payload) {
        jdbc.update("insert into card_outbox(id,aggregate_id,event_index,event_type,routing_key,payload,created_at,next_attempt_at,attempts,correlation_id) values(?,?,?,?,?,?,?,?,0,?)",
                id,aggregate,index,type,route,mapper.writeValueAsString(new com.minibank.foundation.DomainEventEnvelope(id,type,1,aggregate,now,org.slf4j.MDC.get("correlationId"),java.util.Map.of("orderId",aggregate.toString()))),java.sql.Timestamp.from(now),java.sql.Timestamp.from(now),org.slf4j.MDC.get("correlationId"));
    }
}
