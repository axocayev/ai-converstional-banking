package com.minibank.customer;

import java.util.UUID;
import com.minibank.foundation.CustomerIdentityResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CustomerIdentityService implements CustomerIdentityResolver {
    private final CustomerRepository customers;
    private final CustomerIdentityRepository identities;
    private final TransactionTemplate transactions;
    public CustomerIdentityService(CustomerIdentityRepository identities, CustomerRepository customers, org.springframework.transaction.PlatformTransactionManager manager) {
        this.identities = identities;
        this.customers = customers;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    @Override
    public UUID resolve(String subject) {
        var customer = customers.findByKeycloakUserId(subject).orElseThrow(CustomerProblem::missing);
        customer.requireActive();
        return customer.getId();
    }
    public UUID getOrCreate(String subject) {
        if (subject == null || subject.isBlank() || subject.length() > 255) throw new IllegalArgumentException("Invalid subject");
        try {
            return transactions.execute(status -> identities.findById(subject)
                    .orElseGet(() -> identities.saveAndFlush(new CustomerIdentity(subject))).getCustomerId());
        } catch (DataIntegrityViolationException concurrentProvision) {
            // The failed insert has rolled back; read the winning mapping in a fresh transaction.
            return transactions.execute(status -> identities.findById(subject).orElseThrow().getCustomerId());
        }
    }
}
