package com.minibank.card;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("postgres") @Testcontainers
class CardPostgresTest extends CardSmokeTest {
    @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6-alpine");
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",POSTGRES::getJdbcUrl); r.add("spring.datasource.username",POSTGRES::getUsername); r.add("spring.datasource.password",POSTGRES::getPassword);
    }
    @Test void concurrentDuplicateOrdersProduceOneOrderAndOutboxEvent() throws Exception {
        var executor=Executors.newFixedThreadPool(6);
        try {
            var gate=new CountDownLatch(1); var tasks=new ArrayList<Future<String>>();
            for(int i=0;i<6;i++) tasks.add(executor.submit(() -> { gate.await(); return create("concurrent").get("id").asText(); }));
            gate.countDown(); var ids=new HashSet<String>(); for(var task:tasks) ids.add(task.get(30,TimeUnit.SECONDS));
            assertEquals(1,ids.size()); assertEquals(1,jdbc.queryForObject("select count(*) from card_orders",Integer.class));
            assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox",Integer.class));
        } finally { executor.shutdownNow(); }
    }
    @Test void simultaneousApprovalsIssueOneCardAndOneIssuedEvent() throws Exception {
        String id=create("approve-race").get("id").asText(); var executor=Executors.newFixedThreadPool(4);
        try {
            var tasks=new ArrayList<Future<?>>(); for(int i=0;i<4;i++) tasks.add(executor.submit(() -> { try { approve(id); } catch(Exception e) { throw new RuntimeException(e); } }));
            for(var task:tasks) task.get(30,TimeUnit.SECONDS);
            assertEquals(1,jdbc.queryForObject("select count(*) from cards",Integer.class));
            assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox where event_type='CardIssued'",Integer.class));
        } finally { executor.shutdownNow(); }
    }
    @Test void postgresRejectsUnmaskedIdentifiersAndAuditEdits() throws Exception {
        String id=create("constraints").get("id").asText(); approve(id);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> jdbc.update("update cards set masked_number='1234 5678 9012 3456'"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> jdbc.update("update card_audit set actor='tampered'"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> jdbc.update("delete from card_audit"));
    }
    @Test void legacyRequestsKeepIdentifiersWithoutIssuingCards() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword())) {
            connection.createStatement().execute("CREATE SCHEMA card_upgrade"); connection.setSchema("card_upgrade");
            var database=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(connection));
            database.setDefaultSchemaName("card_upgrade"); database.setLiquibaseSchemaName("card_upgrade");
            var migration=new liquibase.Liquibase("db/changelog/db.changelog-master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),database);
            migration.update(1,new liquibase.Contexts(),new liquibase.LabelExpression());
            String id=UUID.randomUUID().toString();
            connection.createStatement().execute("INSERT INTO cards(id,owner_subject,created_at,account_id,label,status) VALUES ('"+id+"','legacy-subject',CURRENT_TIMESTAMP,'11111111-1111-4111-8111-111111111111','Legacy card','REQUESTED')");connection.commit();
            migration.update(new liquibase.Contexts(),new liquibase.LabelExpression());
            var row=connection.createStatement().executeQuery("select id,status,owner_subject from card_orders");
            assertTrue(row.next());assertEquals(id,row.getString(1));assertEquals("REQUESTED",row.getString(2));assertEquals("legacy-subject",row.getString(3));assertFalse(row.next());
            row=connection.createStatement().executeQuery("select count(*) from cards");assertTrue(row.next());assertEquals(0,row.getInt(1));
        }
    }

}
