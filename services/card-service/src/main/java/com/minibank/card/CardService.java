package com.minibank.card;

import java.util.*;
import com.minibank.foundation.*;
import com.minibank.security.StaffScope;
import com.minibank.security.AccessPolicy;
import org.springframework.data.domain.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
@Service
public class CardService {
    private final CardProductRepository products;
    private final CardOrderRepository orders;
    private final CardRepository cards;
    private final CustomerAccess customers;
    private final CustomerIdentityResolver identities;
    private final AccountOwnershipClient ownership;
    private final CardAccountClient accounts;
    private final CardAudit audit;
    private final CardOutbox outbox;
    private final TransactionTemplate transactions;
    public CardService(CardProductRepository products,CardOrderRepository orders,CardRepository cards,CustomerAccess customers,
            CustomerIdentityResolver identities,AccountOwnershipClient ownership,CardAccountClient accounts,CardAudit audit,CardOutbox outbox,PlatformTransactionManager manager) {
        this.products=products; this.orders=orders; this.cards=cards; this.customers=customers; this.identities=identities;
        this.ownership=ownership; this.accounts=accounts; this.audit=audit; this.outbox=outbox; this.transactions=new TransactionTemplate(manager);
    }
    public List<CardProductResponse> products(Jwt user) { customers.requireCustomer(user); return products.findByActiveTrueOrderByAnnualFeeAsc().stream().map(CardProductResponse::from).toList(); }
    private UUID owner(Jwt user) { UUID customer=customers.requireCustomer(user); orders.bindLegacy(user.getSubject(),customer); return customer; }
    public List<CardOrderResponse> orders(Jwt user) { return orders.findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(user.getSubject(),owner(user)).stream().map(CardOrderResponse::from).toList(); }
    public CardOrderResponse order(UUID id,Jwt user) {
        UUID customer=owner(user); var o=orders.findById(id).filter(v -> v.getOwnerSubject().equals(user.getSubject()) && customer.equals(v.getCustomerId())).orElseThrow(CardProblem::orderMissing);
        return CardOrderResponse.from(o);
    }
    public List<CardResponse> cards(Jwt user) { return cards.findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(user.getSubject(),owner(user)).stream().map(CardResponse::from).toList(); }
    public CardResponse card(UUID id,Jwt user) { return CardResponse.from(cards.findByIdAndOwnerSubjectAndCustomerId(id,user.getSubject(),owner(user)).orElseThrow(CardProblem::missing)); }
    public CardOrderResponse create(CreateCardOrderRequest request,String key,Jwt user) {
        if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}") || key.startsWith("legacy:")) throw new CardProblem(400,"INVALID_IDEMPOTENCY_KEY","A non-reserved Idempotency-Key of 1–128 ASCII letters, digits, dot, underscore, colon or hyphen is required");
        UUID customer=owner(user);
        var product=products.findById(request.productId()).orElseThrow(CardService::productMissing);
        var replay=replay(request,key,user,customer);
        if(replay.isPresent()) return replay.get();
        requireAvailable(product);
        // Remote checks finish before any database lock is taken.
        ownership.requireOwned(request.accountId());
        requireAccount(request.accountId(),customer,product.getCurrency());
        return transactions.execute(status -> {
            // Product locking serializes same-payload replays before the unique customer/key constraint is reached.
            var locked=products.lockById(request.productId()).orElseThrow(CardService::productMissing);
            var winner=replay(request,key,user,customer);
            if(winner.isPresent()) return winner.get();
            requireAvailable(locked);
            var order=orders.saveAndFlush(new CardOrder(request,user.getSubject(),customer,key));
            audit.record(order.getId(),null,"REQUESTED",user.getSubject(),null); outbox.ordered(order);
            return CardOrderResponse.from(order);
        });
    }
    private static CardProblem productMissing() { return new CardProblem(404,"CARD_PRODUCT_NOT_FOUND","Card product not found"); }
    private Optional<CardOrderResponse> replay(CreateCardOrderRequest request,String key,Jwt user,UUID customer) {
        return orders.findByOwnerSubjectAndIdempotencyKey(user.getSubject(),key).map(original -> {
            if(!original.getAccountId().equals(request.accountId()) || !original.getProductId().equals(request.productId()) || !customer.equals(original.getCustomerId())) throw CardProblem.conflict();
            return CardOrderResponse.from(original);
        });
    }
    /** Legacy orders have no canonical customer until first use; staff scope can only be checked once it is bound. */
    private void requireScope(CardOrder order,Jwt operator) {
        if(order.getCustomerId()==null) order.bind(identities.resolve(order.getOwnerSubject()));
        StaffScope.require(operator,order.getCustomerId());
    }
    @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review')")
    public Page<CardOrderResponse> review(int page,int size,Jwt jwt) {
        if(page<0||size<1||size>50) throw new CardProblem(400,"INVALID_PAGE","Invalid review page");
        var pageable=PageRequest.of(page,size,Sort.by("createdAt","id"));
        if(AccessPolicy.permit(jwt,"ADMIN","customers:read")) return orders.findByStatus(CardOrderStatus.REQUESTED,pageable).map(CardOrderResponse::from);
        var ids=StaffScope.assigned(jwt);
        return (ids.isEmpty()?Page.<CardOrder>empty(pageable):orders.findByStatusAndCustomerIdIn(CardOrderStatus.REQUESTED,ids,pageable)).map(CardOrderResponse::from);
    }
    @Transactional
    @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review') and hasAuthority('PERM_cards:approve') and hasAuthority('SCOPE_cards:approve')")
    public CardOrderResponse approve(UUID id,Jwt operator) {
        var order=orders.lockById(id).orElseThrow(CardProblem::orderMissing);requireScope(order,operator);
        if(order.getStatus()==CardOrderStatus.ISSUED) return CardOrderResponse.from(order);
        if(order.getStatus()!=CardOrderStatus.REQUESTED) throw new CardProblem(409,"CARD_ORDER_STATE_CONFLICT","Only requested orders may be approved");
        UUID customer=identities.resolve(order.getOwnerSubject());
        order.bind(customer);
        if(!customer.equals(order.getCustomerId())) throw new CardProblem(409,"CUSTOMER_IDENTITY_CONFLICT","Customer identity changed");
        var product=products.findById(order.getProductId()).orElseThrow(); requireAvailable(product);
        requireAccount(order.getAccountId(),customer,product.getCurrency());
        order.approve(operator.getSubject());
        // Flush legacy canonical binding before the card's composite foreign key is inserted.
        orders.flush();
        audit.record(id,null,"APPROVED",operator.getSubject(),null);
        var card=cards.saveAndFlush(new Card(order));
        order.issue(); orders.flush();
        audit.record(id,card.getId(),"ISSUED",operator.getSubject(),null); outbox.issued(order,card);
        return CardOrderResponse.from(order);
    }
    @Transactional
    @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review') and hasAuthority('PERM_cards:approve') and hasAuthority('SCOPE_cards:approve')")
    public CardOrderResponse reject(UUID id,String reason,Jwt operator) {
        var order=orders.lockById(id).orElseThrow(CardProblem::orderMissing);requireScope(order,operator);
        if(order.getStatus()==CardOrderStatus.REJECTED && Objects.equals(order.getRejectionReason(),reason.strip())) return CardOrderResponse.from(order);
        order.reject(operator.getSubject(),reason); orders.flush(); audit.record(id,null,"REJECTED",operator.getSubject(),reason.strip());
        return CardOrderResponse.from(order);
    }
    @Transactional
    public CardResponse activate(UUID id,Jwt user) {
        UUID customer=owner(user);
        var card=cards.lockOwned(id,user.getSubject(),customer).orElseThrow(CardProblem::missing);
        ownership.requireOwned(card.getAccountId());
        var product=products.findById(card.getProductId()).orElseThrow();
        requireAccount(card.getAccountId(),customer,product.getCurrency());
        boolean changed=card.getStatus()!=CardStatus.ACTIVE;
        card.activate(); cards.flush();
        if(changed) audit.record(card.getOrderId(),id,"ACTIVATED",user.getSubject(),null);
        return CardResponse.from(card);
    }
    private void requireAvailable(CardProduct product) {
        if(!product.isActive() || product.getType()!=CardType.DEBIT) throw new CardProblem(409,"CARD_PRODUCT_UNAVAILABLE","Card product is unavailable");
    }
    private void requireAccount(UUID id,UUID customer,String currency) {
        var account=accounts.read(id);
        if(!customer.equals(account.customerId())) throw new CardProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
        if(!"ACTIVE".equals(account.status())) throw new CardProblem(409,"ACCOUNT_INACTIVE","Account must be active");
        if(!currency.equals(account.currency())) throw new CardProblem(422,"CARD_CURRENCY_MISMATCH","Account and product currencies must match");
    }
}
