package com.minibank.account;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import com.minibank.foundation.CustomerIdentityResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** A local-only CLI, not an HTTP endpoint. Run with --server.port=0 and explicit opt-ins. */
@Component
@Profile("dev-funding")
@ConditionalOnProperty(name="minibank.dev-funding.enabled",havingValue="true")
public class DevelopmentFunding implements ApplicationRunner {
    private final boolean allowed;
    private final String subjects;
    private final PostingService accounts;
    private final PostingTransaction postings;
    private final CustomerIdentityResolver identities;
    private final ConfigurableApplicationContext context;
    public DevelopmentFunding(@Value("${MINIBANK_DEMO_MODE:false}") boolean allowed,
            @Value("${DEV_FUNDING_SUBJECTS:}") String subjects, PostingService accounts, PostingTransaction postings,
            CustomerIdentityResolver identities, ConfigurableApplicationContext context) {
        this.allowed=allowed; this.subjects=subjects; this.accounts=accounts; this.postings=postings; this.identities=identities; this.context=context;
    }
    @Override public void run(ApplicationArguments args) {
        if (!allowed || subjects.isBlank()) throw new IllegalStateException("Development funding requires local demo mode and explicit customer subjects");
        var ids = subjects.split(",");
        if (ids.length > 10) throw new IllegalArgumentException("At most ten development accounts per initialization");
        for (String text : ids) {
            String subject = UUID.fromString(text.strip()).toString();
            var account = accounts.firstForDevelopment(subject);
            UUID id = account.getId();
            UUID owner = identities.resolve(account.ownerSubject());
            UUID operation = UUID.nameUUIDFromBytes(("minibank-dev-funding:"+id).getBytes(StandardCharsets.UTF_8));
            postings.execute(new PostingCommand(operation,"dev-funding:"+id,id,OperationType.DEV_INITIALIZATION,null,id,
                    new BigDecimal("1000.00"),"AZN","Development opening funds","dev-initializer","development",null,owner));
        }
        context.close();
    }
}
