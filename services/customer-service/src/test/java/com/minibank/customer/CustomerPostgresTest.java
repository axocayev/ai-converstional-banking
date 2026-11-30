package com.minibank.customer;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import liquibase.Liquibase;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
@Testcontainers
class CustomerPostgresTest extends CustomerApiContract {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine")
            .withDatabaseName("customer_test").withUsername("test").withPassword(UUID.randomUUID().toString());
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
    @Autowired JdbcTemplate jdbc;
    @Test void databaseEnforcesUniqueIdentityNumberEmailAndStatus() throws Exception {
        var a = register("alice"); var b = register("bob");
        String id = b.get("id").asText();
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE customers SET customer_number=? WHERE id=?", a.get("customerNumber").asText(), UUID.fromString(id)));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE customers SET email=? WHERE id=?", "alice@example.test", UUID.fromString(id)));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE customers SET keycloak_user_id='alice' WHERE id=?", UUID.fromString(id)));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE customers SET status='UNKNOWN' WHERE id=?", UUID.fromString(id)));
    }
    @Test void migratesLegacyDuplicateProfilesWithoutChangingCanonicalCustomerId() throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.createStatement().execute("CREATE SCHEMA legacy_upgrade"); connection.setSchema("legacy_upgrade");
            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName("legacy_upgrade"); database.setLiquibaseSchemaName("legacy_upgrade");
            var migration = new Liquibase("db/changelog/db.changelog-master.yaml", new ClassLoaderResourceAccessor(), database);
            migration.update(1, new Contexts(), new LabelExpression());
            connection.createStatement().execute("INSERT INTO customers(id, owner_subject, full_name, email, created_at) VALUES ('11111111-1111-4111-8111-111111111111','legacy-user','Legacy Customer','Legacy@example.test','2025-01-01T00:00:00Z'),('22222222-2222-4222-8222-222222222222','legacy-user','Duplicate Profile','duplicate@example.test','2025-02-01T00:00:00Z')"); connection.commit();
            migration.update(new Contexts(), new LabelExpression());
            var result = connection.createStatement().executeQuery("SELECT id,keycloak_user_id,email,status,customer_number FROM customers");
            assertTrue(result.next()); assertEquals("11111111-1111-4111-8111-111111111111",result.getString(1));
            assertEquals("legacy-user",result.getString(2)); assertEquals("legacy@example.test",result.getString(3));
            assertEquals("ACTIVE",result.getString(4)); assertTrue(result.getString(5).startsWith("MB")); assertFalse(result.next());
            var legacy = connection.createStatement().executeQuery("SELECT COUNT(*) FROM customer_profiles_legacy"); legacy.next(); assertEquals(2,legacy.getInt(1));
        }
    }
    @Test void concurrentUpdatesCannotBothUseTheSameVersion() throws Exception {
        register("alice");
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CountDownLatch(1);
            var first = pool.submit(() -> { gate.await(); return update("First"); });
            var second = pool.submit(() -> { gate.await(); return update("Second"); }); gate.countDown();
            var statuses = java.util.stream.Stream.of(first.get(), second.get()).sorted().toList();
            assertEquals(java.util.List.of(200,409), statuses);
        }
    }
    @Test void concurrentRegistrationCreatesOneCanonicalAggregate() throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CountDownLatch(1);
            var first = pool.submit(() -> { gate.await(); return createAlice(); });
            var second = pool.submit(() -> { gate.await(); return createAlice(); }); gate.countDown();
            assertEquals(java.util.List.of(201,409), java.util.stream.Stream.of(first.get(),second.get()).sorted().toList());
            assertEquals(1,customers.count()); assertEquals(1,identities.count());
            assertEquals(identities.findById("alice").orElseThrow().getCustomerId(), customers.findByKeycloakUserId("alice").orElseThrow().getId());
        }
    }
    private int createAlice() throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/customers")
                .header("Authorization", alice()).contentType("application/json")
                .content(mapper.writeValueAsString(new CreateCustomerRequest("Concurrent","Customer","alice@example.test",null))))
                .andReturn().getResponse().getStatus();
    }
    private int update(String name) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/customers/me")
                .header("Authorization", alice()).contentType("application/json")
                .content(mapper.writeValueAsString(new UpdateCustomerRequest(name,null,null,null,0L))))
                .andReturn().getResponse().getStatus();
    }
}
