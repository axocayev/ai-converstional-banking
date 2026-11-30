package com.minibank.transfer;

import java.util.*;
import org.junit.jupiter.api.*;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

class TransferOutboxPublisherTest {
    JdbcTemplate jdbc;TransactionTemplate tx;UUID id;
    @BeforeEach void database() {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        jdbc.execute("create table transfer_outbox(id uuid primary key,payload varchar(8000),created_at timestamp with time zone,next_attempt_at timestamp with time zone,published_at timestamp with time zone,attempts int,last_error varchar(250),correlation_id varchar(64))");
        id=UUID.randomUUID();jdbc.update("insert into transfer_outbox(id,payload,created_at,next_attempt_at,attempts) values(?,'{}',current_timestamp,current_timestamp,0)",id);
    }
    @Test void confirmedDeliveryIsMarkedAndNotRepeated() {
        var delivered=new ArrayList<UUID>();var publisher=new TransferOutboxPublisher(jdbc,tx,(event,type,route,payload,correlation) -> { delivered.add(event);assertEquals("TransferCompleted",type);assertEquals("transfer.completed",route); });
        assertTrue(publisher.publishOne());assertFalse(publisher.publishOne());assertEquals(List.of(id),delivered);
    }
    @Test void failedDeliveryRemainsDurableAndRetriesTheSameEventId() {
        var attempts=new ArrayList<UUID>();
        new TransferOutboxPublisher(jdbc,tx,(event,type,route,payload,correlation) -> { attempts.add(event);throw new IllegalStateException("Broker unavailable"); }).publishOne();
        assertEquals(1,jdbc.queryForObject("select attempts from transfer_outbox",Integer.class));assertNull(jdbc.queryForObject("select published_at from transfer_outbox",java.sql.Timestamp.class));
        jdbc.update("update transfer_outbox set next_attempt_at=current_timestamp");new TransferOutboxPublisher(jdbc,tx,(event,type,route,payload,correlation) -> attempts.add(event)).publishOne();
        assertEquals(List.of(id,id),attempts);
    }
}
