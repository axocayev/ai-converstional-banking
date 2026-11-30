package com.minibank.customer;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_status_changes")
public class CustomerStatusChange {
    @Id private UUID id;
    @Column(nullable = false) private UUID customerId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private CustomerStatus previousStatus;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private CustomerStatus newStatus;
    @Column(nullable = false, length = 250) private String reason;
    @Column(nullable = false, length = 255) private String changedBy;
    @Column(nullable = false) private Instant changedAt;
    protected CustomerStatusChange() {}
    public CustomerStatusChange(UUID customerId, CustomerStatus previous, CustomerStatus next,
                                 String reason, String actor, Instant now) {
        id = UUID.randomUUID(); this.customerId = customerId; previousStatus = previous; newStatus = next;
        this.reason = reason.strip(); changedBy = actor; changedAt = now;
    }
}
