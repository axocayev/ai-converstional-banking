package com.minibank.customer;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {
    @Mock CustomerRepository repository;
    @Mock CustomerIdentityService identities;
    @Mock CurrentCustomerSubject subject;
    @Mock CustomerNumberGenerator numbers;
    @Mock CustomerStatusChangeRepository audit;
    CustomerService service;
    @BeforeEach void setUp() {
        service = new CustomerService(repository, identities, subject, numbers, new CustomerMapper(), audit,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    }
    @Test void selfLookupUsesAuthenticatedSubject() {
        when(subject.require()).thenReturn("signed-subject"); when(repository.findByKeycloakUserId("signed-subject")).thenReturn(Optional.empty());
        assertEquals("CUSTOMER_NOT_FOUND", assertThrows(CustomerProblem.class, () -> service.me()).code());
        verify(repository).findByKeycloakUserId("signed-subject");
    }
    @Test void registrationUsesCanonicalRegistryIdAndServerNumber() {
        UUID canonical = UUID.randomUUID(); when(subject.require()).thenReturn("signed-subject");
        when(identities.getOrCreate("signed-subject")).thenReturn(canonical); when(numbers.next()).thenReturn("MB0000000001");
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        var result = service.register(new CreateCustomerRequest("Ada", "Lovelace", "Ada@example.test", null));
        assertEquals(canonical, result.id()); assertEquals("signed-subject", result.keycloakUserId());
        assertEquals("ada@example.test", result.email()); assertEquals("MB0000000001", result.customerNumber());
    }
    @Test void blockedCustomerCannotBeEdited() {
        var customer = new Customer(UUID.randomUUID(), "subject", "MB1", new CreateCustomerRequest("A", "B", "a@example.test", null), Instant.now());
        customer.changeStatus(CustomerStatus.BLOCKED, 0, Instant.now());
        when(subject.require()).thenReturn("subject"); when(repository.findByKeycloakUserId("subject")).thenReturn(Optional.of(customer));
        assertEquals("CUSTOMER_BLOCKED", assertThrows(CustomerProblem.class,
                () -> service.updateMe(new UpdateCustomerRequest("Changed", null, null, null, 0L))).code());
        verify(repository, never()).saveAndFlush(any());
    }
}
