package com.minibank.customer;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "customer_identities")
public class CustomerIdentity implements org.springframework.data.domain.Persistable<String> {
    @Transient private boolean newEntity = true;
    @Override public String getId() { return subject; }
    @Override public boolean isNew() { return newEntity; }
    @PostLoad @PostPersist void persisted() { newEntity = false; }
    @Id
    @Column(length = 255)
    private String subject;
    @Column(nullable = false, unique = true, updatable = false)
    private UUID customerId;
    protected CustomerIdentity() {}
    CustomerIdentity(String subject) { this.subject = subject; this.customerId = UUID.randomUUID(); }
    public UUID getCustomerId() { return customerId; }
}
