package com.minibank.customer;

import java.time.Clock;
import java.util.UUID;
import com.minibank.security.StaffScope;
import com.minibank.security.AccessPolicy;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {
    private final CustomerRepository customers;
    private final CustomerIdentityService identities;
    private final CurrentCustomerSubject subject;
    private final CustomerNumberGenerator numbers;
    private final CustomerMapper mapper;
    private final CustomerStatusChangeRepository changes;
    private final Clock clock;
    public CustomerService(CustomerRepository customers, CustomerIdentityService identities, CurrentCustomerSubject subject,
                           CustomerNumberGenerator numbers, CustomerMapper mapper, CustomerStatusChangeRepository changes, Clock clock) {
        this.customers = customers; this.identities = identities; this.subject = subject; this.numbers = numbers;
        this.mapper = mapper; this.changes = changes; this.clock = clock;
    }
    private Customer current() { return customers.findByKeycloakUserId(subject.require()).orElseThrow(CustomerProblem::missing); }
    @Transactional(readOnly = true)
    public CustomerResponse me() { return mapper.response(current()); }
    @Transactional
    public CustomerResponse register(CreateCustomerRequest request) {
        String owner = subject.require();
        if (customers.existsByKeycloakUserId(owner)) throw CustomerProblem.exists();
        if (customers.existsByEmail(Customer.normalizeEmail(request.email()))) throw CustomerProblem.emailInUse();
        var id = identities.getOrCreate(owner);
        return mapper.response(customers.saveAndFlush(new Customer(id, owner, numbers.next(), request, clock.instant())));
    }
    @Transactional
    public CustomerResponse updateMe(UpdateCustomerRequest request) {
        var customer = current();
        customer.requireActive();
        customer.requireVersion(request.version());
        if (request.email() != null && customers.existsByEmailAndIdNot(Customer.normalizeEmail(request.email()), customer.getId())) {
            throw CustomerProblem.emailInUse();
        }
        customer.update(request, clock.instant());
        return mapper.response(customers.saveAndFlush(customer));
    }
    @Transactional(readOnly = true)
    @PreAuthorize("((hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_customers:read') and hasAuthority('SCOPE_customers:read'))")
    public CustomerResponse forOperator(UUID id,Jwt jwt) { StaffScope.require(jwt,id);return mapper.response(customers.findById(id).orElseThrow(CustomerProblem::missing)); }
    @Transactional(readOnly=true)
    @PreAuthorize("((hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_customers:read') and hasAuthority('SCOPE_customers:read'))")
    public Page<CustomerResponse> search(String q,int page,int size,Jwt jwt) {
        String term=q==null?"":q.strip();
        if(term.length()<2 || term.length()>80 || page<0 || size<1 || size>50) throw CustomerProblem.invalidSearch();
        var pageable=PageRequest.of(page,size,Sort.by("customerNumber","id"));
        if(AccessPolicy.permit(jwt,"ADMIN","customers:read")) return customers.searchAll(term,pageable).map(mapper::response);
        var ids=StaffScope.assigned(jwt);
        return ids.isEmpty()?Page.empty(pageable):customers.searchScoped(ids,term,pageable).map(mapper::response);
    }
    @Transactional
    @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_customers:read') and hasAuthority('SCOPE_customers:read') and hasAuthority('PERM_customers:manage') and hasAuthority('SCOPE_customers:manage')")
    public CustomerResponse changeStatus(UUID id, ChangeCustomerStatusRequest request, Jwt operator) {
        StaffScope.require(operator,id);
        var customer = customers.findById(id).orElseThrow(CustomerProblem::missing);
        var previous = customer.getStatus();
        var now = clock.instant();
        if (customer.changeStatus(request.status(), request.version(), now)) {
            changes.save(new CustomerStatusChange(id, previous, request.status(), request.reason(), operator.getSubject(), now));
        }
        return mapper.response(customers.saveAndFlush(customer));
    }
    @Transactional(readOnly = true)
    public CustomerEligibilityResponse eligibility(UUID id) {
        var customer = customers.findById(id).orElseThrow(CustomerProblem::missing);
        boolean eligible = customer.getStatus() == CustomerStatus.ACTIVE;
        return new CustomerEligibilityResponse(id, customer.getStatus(), eligible, eligible ? null : "CUSTOMER_BLOCKED", clock.instant());
    }
}
