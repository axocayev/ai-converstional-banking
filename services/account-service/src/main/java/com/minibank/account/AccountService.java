package com.minibank.account;

import java.util.List;
import java.util.UUID;
import com.minibank.security.StaffScope;
import com.minibank.foundation.CustomerAccess;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final CustomerAccess customers;
    private final JdbcTemplate jdbc;
    public AccountService(AccountRepository accounts, LedgerRepository ledger, CustomerAccess customers, JdbcTemplate jdbc) {
        this.accounts = accounts; this.ledger = ledger; this.customers = customers; this.jdbc = jdbc;
    }
    private UUID owner(Jwt jwt) {
        UUID canonical = customers.requireCustomer(jwt);
        accounts.bindLegacyOwnership(jwt.getSubject(), canonical);
        return canonical;
    }
    @org.springframework.security.access.prepost.PreAuthorize("((hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_customers:read') and hasAuthority('SCOPE_customers:read'))")
    public org.springframework.data.domain.Page<AccountResponse> staff(UUID customerId,int page,int size,Jwt jwt) {
        StaffScope.require(jwt,customerId);
        if(page<0||size<1||size>50) throw new IllegalArgumentException("Invalid page");
        return accounts.findByCustomerId(customerId,org.springframework.data.domain.PageRequest.of(page,size,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC,"createdAt","id"))).map(AccountResponse::from);
    }
    public List<AccountResponse> list(Jwt jwt) {
        return accounts.findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(jwt.getSubject(), owner(jwt))
                .stream().map(AccountResponse::from).toList();
    }
    public AccountResponse get(UUID id, Jwt jwt) { return AccountResponse.from(owned(id, jwt)); }
    private Account owned(UUID id, Jwt jwt) {
        return accounts.findByIdAndOwnerSubjectAndCustomerId(id, jwt.getSubject(), owner(jwt)).orElseThrow(AccountProblem::missing);
    }
    public PageResponse<LedgerEntryResponse> transactions(UUID id, int page, int size, Jwt jwt) {
        owned(id, jwt);
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("bookingTime"), Sort.Order.desc("id")));
        return PageResponse.from(ledger.findByAccountId(id, pageable).map(LedgerEntryResponse::from));
    }
    @Transactional
    public AccountResponse open(CreateAccountRequest request, Jwt jwt) {
        Money.currency(request.currency());
        UUID canonical = owner(jwt);
        Long number = jdbc.queryForObject("select nextval('account_number_seq')", Long.class);
        return AccountResponse.from(accounts.saveAndFlush(new Account(request, jwt.getSubject(), canonical, "MB%016d".formatted(number))));
    }
}
