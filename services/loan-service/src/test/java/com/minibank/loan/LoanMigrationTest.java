package com.minibank.loan;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LoanMigrationTest {
    @Test void seedsProductsOnceAndArchivesLegacyApprovalsWithoutCredit() throws Exception {
        try(var c=java.sql.DriverManager.getConnection("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","")) {
            var db=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(c));
            var migration=new liquibase.Liquibase("db/changelog/db.changelog-master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),db);
            migration.update(1,new liquibase.Contexts(),new liquibase.LabelExpression());
            c.createStatement().execute("insert into loans(id,owner_subject,created_at,amount,currency,term_months,status) values('11111111-1111-4111-8111-111111111111','legacy',CURRENT_TIMESTAMP,1000,'AZN',12,'APPROVED')");c.commit();
            migration.update(new liquibase.Contexts(),new liquibase.LabelExpression());migration.update(new liquibase.Contexts(),new liquibase.LabelExpression());
            var row=c.createStatement().executeQuery("select count(*) from loan_products");assertTrue(row.next());assertEquals(2,row.getInt(1));
            row=c.createStatement().executeQuery("select status from legacy_loan_requests");assertTrue(row.next());assertEquals("APPROVED",row.getString(1));
            for(String table:new String[]{"loans","loan_applications","loan_decision_audit"}) {row=c.createStatement().executeQuery("select count(*) from "+table);assertTrue(row.next());assertEquals(0,row.getInt(1));}
        }
    }
}
