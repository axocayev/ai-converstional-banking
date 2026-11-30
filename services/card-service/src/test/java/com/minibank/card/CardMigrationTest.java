package com.minibank.card;

import java.sql.DriverManager;
import java.util.UUID;
import liquibase.*;
import liquibase.database.*;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CardMigrationTest {
    @Test void freshMigrationSeedsExactlyTwoProductsAndCanBeRepeated() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","")) {
            var database=DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            var migration=new Liquibase("db/changelog/db.changelog-master.yaml",new ClassLoaderResourceAccessor(),database);
            migration.update(new Contexts(),new LabelExpression()); migration.update(new Contexts(),new LabelExpression());
            var row=connection.createStatement().executeQuery("select count(*) from card_products where active=true");assertTrue(row.next());assertEquals(2,row.getInt(1));
        }
    }
    @Test void legacyRequestsAreArchivedAndMigratedWithoutIssuingCards() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","")) {
            var database=DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            var migration=new Liquibase("db/changelog/db.changelog-master.yaml",new ClassLoaderResourceAccessor(),database);
            migration.update(1,new Contexts(),new LabelExpression());
            String id=UUID.randomUUID().toString();
            connection.createStatement().execute("insert into cards(id,owner_subject,created_at,account_id,label,status) values('"+id+"','legacy',CURRENT_TIMESTAMP,'11111111-1111-4111-8111-111111111111','Archived label','REQUESTED')");connection.commit();
            migration.update(new Contexts(),new LabelExpression());
            var row=connection.createStatement().executeQuery("select id,status,owner_subject from card_orders");assertTrue(row.next());assertEquals(id,row.getString(1));assertEquals("REQUESTED",row.getString(2));assertEquals("legacy",row.getString(3));assertFalse(row.next());
            row=connection.createStatement().executeQuery("select count(*) from cards");assertTrue(row.next());assertEquals(0,row.getInt(1));
            row=connection.createStatement().executeQuery("select label from legacy_card_requests");assertTrue(row.next());assertEquals("Archived label",row.getString(1));
            row=connection.createStatement().executeQuery("select count(*) from card_audit");assertTrue(row.next());assertEquals(1,row.getInt(1));
        }
    }
}
