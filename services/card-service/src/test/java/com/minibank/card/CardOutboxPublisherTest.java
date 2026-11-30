package com.minibank.card;

import java.util.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class CardOutboxPublisherTest {
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    CardOrder order;
    @BeforeEach void database() {
        var ds=new JdbcDataSource(); ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        jdbc=new JdbcTemplate(ds); tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        // This fixture exercises outbox delivery. The full DDL is covered by CardMigrationTest.
        jdbc.execute("create table card_orders(id uuid primary key,owner_subject varchar(255),customer_id uuid,account_id uuid,product_id uuid,idempotency_key varchar(128),status varchar(20),created_at timestamp with time zone,updated_at timestamp with time zone,created_by varchar(255),version bigint)");
        jdbc.execute("create table card_outbox(id uuid primary key,aggregate_id uuid references card_orders(id),event_index integer,event_type varchar(40),routing_key varchar(80),payload varchar(8000),created_at timestamp with time zone,next_attempt_at timestamp with time zone,published_at timestamp with time zone,attempts integer default 0,last_error varchar(250),correlation_id varchar(64),unique(aggregate_id,event_index))");
        order=new CardOrder(new CreateCardOrderRequest(UUID.randomUUID(),UUID.fromString("50000000-0000-4000-8000-000000000001")),"alice",UUID.randomUUID(),"key");
        jdbc.update("insert into card_orders(id,owner_subject,customer_id,account_id,product_id,idempotency_key,status,created_at,updated_at,created_by,version) values(?,?,?,?,?,?,'REQUESTED',current_timestamp,current_timestamp,'alice',0)",
                order.getId(),"alice",order.getCustomerId(),order.getAccountId(),order.getProductId(),"key");
        new CardOutbox(jdbc,new ObjectMapper()).ordered(order);
    }
    @Test void marksOnlyConfirmedDeliveryAndUsesStableEventId() {
        var sent=new ArrayList<UUID>();
        var publisher=new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> { sent.add(id); assertEquals("CardOrdered",type); assertTrue(payload.contains(id.toString())); });
        assertTrue(publisher.publishOne()); assertFalse(publisher.publishOne()); assertEquals(1,sent.size());
        assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox where published_at is not null",Integer.class));
    }
    @Test void failedBrokerRetainsEventAndRetryReusesIdentifier() {
        var sent=new ArrayList<UUID>();
        var failing=new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> { sent.add(id); throw new IllegalStateException("Broker down"); });
        assertTrue(failing.publishOne()); assertFalse(failing.publishOne());
        assertEquals(0,jdbc.queryForObject("select count(*) from card_outbox where published_at is not null",Integer.class));
        assertEquals(1,jdbc.queryForObject("select attempts from card_outbox",Integer.class));
        jdbc.update("update card_outbox set next_attempt_at=current_timestamp");
        new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> sent.add(id)).publishOne();
        assertEquals(2,sent.size()); assertEquals(sent.get(0),sent.get(1));
    }
    @Test void issuedEventCannotOvertakeUnpublishedOrderedEvent() {
        order.approve("operator"); new CardOutbox(jdbc,new ObjectMapper()).issued(order,new Card(order));
        jdbc.update("update card_outbox set next_attempt_at=DATEADD('DAY',1,current_timestamp) where event_index=1");
        var routes=new ArrayList<String>();
        var publisher=new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> routes.add(key));
        assertFalse(publisher.publishOne());
        jdbc.update("update card_outbox set next_attempt_at=current_timestamp"); publisher.publish();
        assertEquals(List.of("card.ordered","card.issued"),routes);
    }
    @Test void surroundingTransactionRollsBackOutboxAppend() {
        assertThrows(IllegalStateException.class,() -> tx.execute(status -> {
            order.approve("operator"); new CardOutbox(jdbc,new ObjectMapper()).issued(order,new Card(order)); throw new IllegalStateException("Rollback");
        }));
        assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox",Integer.class));
    }
    @Test void concurrentWorkersSkipAnEventAlreadyBeingPublished() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1); var release=new java.util.concurrent.CountDownLatch(1);
        var sent=new java.util.concurrent.atomic.AtomicInteger(); var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var first=new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> { sent.incrementAndGet(); entered.countDown(); if(!release.await(5,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Test release timed out"); });
            var pending=pool.submit(first::publishOne);
            assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));
            var second=new CardOutboxPublisher(jdbc,tx,(id,type,key,payload,correlation) -> sent.incrementAndGet());
            assertFalse(second.publishOne()); release.countDown(); assertTrue(pending.get(5,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,sent.get());
        } finally { release.countDown(); pool.shutdownNow(); }
    }

}
