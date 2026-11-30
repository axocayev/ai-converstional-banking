package com.minibank.card;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CardDomainTest {
    CardOrder order() { return new CardOrder(new CreateCardOrderRequest(UUID.randomUUID(),UUID.randomUUID()),"customer-subject",UUID.randomUUID(),"key"); }
    @Test void requestedOrderHasImmutableCustomerAndAuditIdentity() {
        var order=order(); assertEquals(CardOrderStatus.REQUESTED,order.getStatus());
        assertEquals("customer-subject",order.getCreatedBy()); assertNull(order.getReviewedAt());
        assertEquals(order.getCreatedAt(),order.getUpdatedAt());
        UUID customer=order.getCustomerId(); order.bind(UUID.randomUUID()); assertEquals(customer,order.getCustomerId());
    }
    @Test void approvalThenIssuancePreservesOperatorAudit() {
        var order=order(); order.approve("operator-subject"); assertEquals(CardOrderStatus.APPROVED,order.getStatus());
        assertEquals("operator-subject",order.getReviewedBy()); assertNotNull(order.getReviewedAt());
        order.issue(); assertEquals(CardOrderStatus.ISSUED,order.getStatus()); assertThrows(CardProblem.class,() -> order.reject("operator","No"));
    }
    @Test void rejectionIsTerminalAndRequiresPriorRequest() {
        var order=order(); order.reject("operator","  Not eligible  "); assertEquals("Not eligible",order.getRejectionReason());
        assertEquals(CardOrderStatus.REJECTED,order.getStatus()); assertThrows(CardProblem.class,() -> order.approve("operator"));
        assertThrows(IllegalStateException.class,order::issue);
    }
    @Test void issuanceWithoutApprovalIsForbidden() { assertThrows(IllegalStateException.class,() -> order().issue()); assertThrows(IllegalStateException.class,() -> new Card(order())); }
    @Test void simulatedCardContainsOnlyFourDisplayDigits() {
        var order=order(); order.approve("operator"); var card=new Card(order);
        assertTrue(card.getMaskedNumber().matches("\\*{4} \\*{4} \\*{4} [0-9]{4}"));
        assertEquals(4,card.getMaskedNumber().chars().filter(Character::isDigit).count());
        assertEquals(order.getCustomerId(),card.getCustomerId()); assertEquals(order.getAccountId(),card.getAccountId());
        assertEquals(order.getProductId(),card.getProductId()); assertEquals(CardStatus.INACTIVE,card.getStatus());
    }
    @Test void activationIsRepeatableButCannotReviveBlockedOrExpiredCard() throws Exception {
        var order=order(); order.approve("operator"); var card=new Card(order); card.activate();
        var activated=card.getActivatedAt(); card.activate(); assertEquals(activated,card.getActivatedAt());
        assertEquals(CardStatus.ACTIVE,card.getStatus());
        var status=Card.class.getDeclaredField("status"); status.setAccessible(true); status.set(card,CardStatus.BLOCKED);
        assertEquals("CARD_BLOCKED",assertThrows(CardProblem.class,card::activate).code());
        status.set(card,CardStatus.INACTIVE); var expiry=Card.class.getDeclaredField("expiry"); expiry.setAccessible(true); expiry.set(card,"2000-01");
        assertEquals("CARD_EXPIRED",assertThrows(CardProblem.class,card::activate).code());
    }
}
