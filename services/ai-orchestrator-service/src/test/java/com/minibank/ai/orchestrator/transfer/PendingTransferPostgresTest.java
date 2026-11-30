package com.minibank.ai.orchestrator.transfer;

import javax.sql.DataSource;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Tag;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("postgres") @Testcontainers
class PendingTransferPostgresTest extends PendingTransferWorkflowTest {
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:17-alpine");
    @Override protected DataSource database(){
        var source=new HikariDataSource();source.setJdbcUrl(postgres.getJdbcUrl());source.setUsername(postgres.getUsername());source.setPassword(postgres.getPassword());source.setMaximumPoolSize(10);
        // Each scenario runs the migrations from scratch, including the PostgreSQL integrity trigger.
        try(var c=source.getConnection();var statement=c.createStatement()){statement.execute("DROP SCHEMA public CASCADE");statement.execute("CREATE SCHEMA public");}
        catch(java.sql.SQLException failure){throw new IllegalStateException(failure);}
        return source;
    }
}
