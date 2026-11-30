package com.minibank.ai.tools;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.minibank.ai.BankingContracts.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransactionSumsTest {
    private final BankingApiClient api = mock(BankingApiClient.class);
    private final CustomerContext context = ToolPolicyTest.context(api, "accounts:read");
    private final UUID id = UUID.randomUUID();
    private final AccountTools tools = new AccountTools(context, api, new ToolAuthorizationPolicy(false));
    private Transaction tx(String direction, String amount, String currency, String instant) {
        return new Transaction(direction, new BigDecimal(amount), currency, Instant.parse(instant));
    }
    private void rows(List<Transaction> items) {
        when(api.account(context, id)).thenReturn(new Balance(id, "AZN", BigDecimal.ZERO, "ACTIVE"));
        when(api.transactions(context, id, 0, 20)).thenReturn(new Transactions(items, 0, 20, items.size()));
    }
    private Result<TransactionSums.Summary> sum(String direction, String period, int limit) {
        return tools.sumTransactions(id, direction, period, "2026-11-01", "2026-11-11", "Asia/Baku", limit);
    }
    @Test void exactTotalsSeparateCurrenciesAndRespectLocalInclusiveDates() {
        rows(List.of(tx("CREDIT", "0.10", "AZN", "2026-11-11T19:59:59Z"),
                tx("DEBIT", "0.20", "AZN", "2026-11-01T00:00:00Z"),
                tx("CREDIT", "5.00", "USD", "2026-10-31T20:00:00Z"),
                tx("CREDIT", "100.00", "AZN", "2026-10-31T19:59:59Z")));
        var result = sum("BOTH", "DAILY", 0);
        assertEquals(Status.OK, result.status());
        assertEquals(new BigDecimal("-0.10"), result.data().totals().getFirst().net());
        assertEquals(2, result.data().totals().getFirst().count());
        assertEquals("USD", result.data().totals().get(1).currency());
        assertEquals(2, result.data().buckets().size());
    }
    @Test void creditAndDebitFiltersApplyBeforeLatestLimit() {
        rows(List.of(tx("CREDIT", "10", "AZN", "2026-11-10T12:00:00Z"),
                tx("DEBIT", "3", "AZN", "2026-11-09T12:00:00Z"),
                tx("DEBIT", "9", "AZN", "2026-11-08T12:00:00Z")));
        assertEquals(new BigDecimal("3"), sum("DEBIT", "TOTAL", 1).data().totals().getFirst().debit());
        assertEquals(new BigDecimal("10"), sum("CREDIT", "TOTAL", 0).data().totals().getFirst().credit());
        assertEquals(LocalDate.parse("2026-11-09"), sum("BOTH", "WEEKLY", 0).data().buckets().getLast().startDate());
        assertEquals(LocalDate.parse("2026-11-01"), sum("BOTH", "MONTHLY", 0).data().buckets().getFirst().startDate());
    }
    @Test void scansBeyondFirstPageAndRejectsChangedLedger() {
        var items = Collections.nCopies(20, tx("DEBIT", "0.10", "AZN", "2026-11-10T12:00:00Z"));
        rows(items);
        when(api.transactions(context, id, 0, 20)).thenReturn(new Transactions(items, 0, 20, 21));
        when(api.transactions(context, id, 1, 20)).thenReturn(new Transactions(List.of(
                tx("CREDIT", "3.00", "AZN", "2026-11-09T12:00:00Z")), 1, 20, 21));
        assertEquals(new BigDecimal("1.00"), sum("BOTH", "TOTAL", 0).data().totals().getFirst().net());
        when(api.transactions(context, id, 1, 20)).thenReturn(new Transactions(List.of(), 1, 20, 22));
        var result = sum("BOTH", "TOTAL", 0);
        assertEquals(Status.UNAVAILABLE, result.status());
        assertNull(result.data());
    }
    @Test void emptyResultsAndInvalidArgumentsAreExplicit() {
        rows(List.of());
        assertEquals(0, sum("BOTH", "TOTAL", 0).data().totals().getFirst().count());
        clearInvocations(api);
        assertEquals(Status.INVALID, sum("OTHER", "TOTAL", 0).status());
        assertEquals(Status.INVALID, sum("BOTH", "TOTAL", 21).status());
        assertEquals(Status.INVALID, tools.sumTransactions(id, "BOTH", "TOTAL", "2026-11-12", "2026-11-01", "Asia/Baku", 0).status());
        verifyNoInteractions(api);
    }
    @Test void permissionDeniedBeforeAnyAccountRead() {
        var deniedContext = ToolPolicyTest.context(api, "loans:apply");
        clearInvocations(api);
        var denied = new AccountTools(deniedContext, api, new ToolAuthorizationPolicy(false));
        assertEquals(Status.DENIED, denied.sumTransactions(id, "BOTH", "TOTAL", "2026-11-01", "2026-11-11", "Asia/Baku", 0).status());
        verifyNoInteractions(api);
    }
}
