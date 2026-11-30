package com.minibank.transfer;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import liquibase.*;
import liquibase.database.*;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import static org.junit.jupiter.api.Assertions.*;
class TransferMigrationTest {
    @Test void legacyRequestsNeverBecomeNewFinancialInstructions() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","")) {
            var database=DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            var migration=new Liquibase("db/changelog/db.changelog-master.yaml",new ClassLoaderResourceAccessor(),database);
            migration.update(1,new Contexts(),new LabelExpression());String id=UUID.randomUUID().toString();
            connection.createStatement().execute("insert into transfers(id,owner_subject,created_at,source_account_id,destination_account_id,amount,currency,status) values('"+id+"','legacy',CURRENT_TIMESTAMP,'11111111-1111-4111-8111-111111111111','22222222-2222-4222-8222-222222222222',1.00,'USD','PENDING')");connection.commit();
            migration.update(new Contexts(),new LabelExpression());migration.update(new Contexts(),new LabelExpression());
            var row=connection.createStatement().executeQuery("select id,status,failure_code,next_attempt_at from transfers");
            assertTrue(row.next());assertEquals(id,row.getString(1));assertEquals("FAILED",row.getString(2));assertEquals("LEGACY_NOT_POSTED",row.getString(3));assertNull(row.getObject(4));assertFalse(row.next());
        }
    }
}
