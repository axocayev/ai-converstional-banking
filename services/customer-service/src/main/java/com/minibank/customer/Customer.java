package com.minibank.customer;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "customers")
public class Customer {
    @Id
    private UUID id;
    @Column(nullable = false, updatable = false, unique = true, length = 255)
    private String keycloakUserId;
    @Column(nullable = false, updatable = false, unique = true, length = 24)
    private String customerNumber;
    @Column(nullable = false, length = 120)
    private String firstName;
    @Column(nullable = false, length = 120)
    private String lastName;
    @Column(nullable = false, unique = true, length = 254)
    private String email;
    @Column(length = 16)
    private String phone;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CustomerStatus status;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;
    @Version
    private Long version;

    protected Customer() {}
    public Customer(UUID id, String subject, String number, CreateCustomerRequest request, Instant now) {
        this.id = Objects.requireNonNull(id);
        keycloakUserId = Objects.requireNonNull(subject);
        customerNumber = Objects.requireNonNull(number);
        firstName = request.firstName().strip();
        lastName = request.lastName().strip();
        email = normalizeEmail(request.email());
        phone = request.phone();
        status = CustomerStatus.ACTIVE;
        createdAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        updatedAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    public static String normalizeEmail(String email) { return email.strip().toLowerCase(Locale.ROOT); }
    public void requireActive() { if (status == CustomerStatus.BLOCKED) throw CustomerProblem.blocked(); }
    public void requireVersion(long expected) { if ((version == null ? 0L : version) != expected) throw CustomerProblem.stale(); }
    public void update(UpdateCustomerRequest request, Instant now) {
        requireActive();
        requireVersion(request.version());
        if (request.firstName() != null) firstName = request.firstName().strip();
        if (request.lastName() != null) lastName = request.lastName().strip();
        if (request.email() != null) email = normalizeEmail(request.email());
        if (request.phone() != null) phone = request.phone();
        updatedAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    public boolean changeStatus(CustomerStatus next, long expectedVersion, Instant now) {
        requireVersion(expectedVersion);
        if (status == next) return false;
        status = next;
        updatedAt = now.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        return true;
    }
    public UUID getId() { return id; }
    public String getKeycloakUserId() { return keycloakUserId; }
    public String getCustomerNumber() { return customerNumber; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public CustomerStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
