package com.minibank.ai.tools;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import com.minibank.ai.BankingContracts.*;

/** Exact aggregation over the ownership-enforcing ledger API. Never returns a partial sum. */
public final class TransactionSums {
    private TransactionSums() {}
    public enum Direction { CREDIT, DEBIT, BOTH }
    public enum Period { DAILY, WEEKLY, MONTHLY, TOTAL }
    public record Total(String currency, long count, BigDecimal credit, BigDecimal debit, BigDecimal net) {}
    public record Bucket(LocalDate startDate, List<Total> totals) {}
    public record Summary(UUID accountId, String direction, String period, LocalDate fromDate,
                          LocalDate toDate, String timeZone, int limit, List<Total> totals, List<Bucket> buckets) {}

    static Summary calculate(BankingApiClient api, CustomerContext context, UUID accountId,
            String direction, String period, String fromDate, String toDate, String timeZone, int limit) {
        Objects.requireNonNull(accountId);
        var filter = Direction.valueOf(direction);
        var grouping = Period.valueOf(period);
        final LocalDate from, to;
        final ZoneId zone;
        try {
            from = LocalDate.parse(fromDate);
            to = LocalDate.parse(toDate);
            zone = ZoneId.of(timeZone);
        } catch (DateTimeException e) { throw new IllegalArgumentException("Invalid dates or zone", e); }
        if (from.isAfter(to) || limit < 0 || limit > 20) throw new IllegalArgumentException("Invalid range or limit");
        // Validates ownership even when the selected range has no rows.
        var account = api.account(context, accountId);
        var totals = new TreeMap<String, Total>();
        totals.put(account.currency(), new Total(account.currency(), 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        var buckets = new TreeMap<LocalDate, Map<String, Total>>();
        long expected = -1, consumed = 0, selected = 0;
        Instant previousTime = Instant.MAX;
        boolean complete = false;
        for (int page = 0; page < 1000 && !complete; page++) {
            var rows = api.transactions(context, accountId, page, 20);
            if (rows == null || rows.items() == null || rows.page() != page || rows.items().size() > 20 || rows.totalElements() < 0)
                throw unavailable("TRANSACTION_PAGE_INVALID");
            if (expected < 0) expected = rows.totalElements();
            if (expected != rows.totalElements()) throw unavailable("TRANSACTIONS_CHANGED_RETRY");
            for (var tx : rows.items()) {
                if (tx.bookingTime() == null || tx.amount() == null || tx.amount().signum() < 0 ||
                        tx.currency() == null || !("CREDIT".equals(tx.direction()) || "DEBIT".equals(tx.direction())) ||
                        tx.bookingTime().isAfter(previousTime)) throw unavailable("TRANSACTION_DATA_INVALID");
                previousTime = tx.bookingTime();
                consumed++;
                var date = tx.bookingTime().atZone(zone).toLocalDate();
                if (date.isBefore(from) || date.isAfter(to) ||
                        (filter != Direction.BOTH && !filter.name().equals(tx.direction()))) continue;
                totals.compute(tx.currency(), (key, value) -> add(value, tx));
                var start = switch (grouping) {
                    case DAILY -> date;
                    case WEEKLY -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                    case MONTHLY -> date.withDayOfMonth(1);
                    case TOTAL -> from;
                };
                buckets.computeIfAbsent(start, key -> new TreeMap<>()).compute(tx.currency(), (key, value) -> add(value, tx));
                if (limit > 0 && ++selected == limit) { complete = true; break; }
            }
            if (!complete && consumed >= expected) complete = true;
            if (!complete && rows.items().isEmpty()) throw unavailable("TRANSACTION_PAGE_INCOMPLETE");
        }
        if (!complete) throw unavailable("TRANSACTION_SCAN_LIMIT_EXCEEDED");
        return new Summary(accountId, filter.name(), grouping.name(), from, to, zone.getId(), limit,
                List.copyOf(totals.values()), buckets.entrySet().stream()
                        .map(e -> new Bucket(e.getKey(), List.copyOf(e.getValue().values()))).toList());
    }

    private static Total add(Total old, Transaction tx) {
        if (old == null) old = new Total(tx.currency(), 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        var credit = old.credit().add("CREDIT".equals(tx.direction()) ? tx.amount() : BigDecimal.ZERO);
        var debit = old.debit().add("DEBIT".equals(tx.direction()) ? tx.amount() : BigDecimal.ZERO);
        return new Total(tx.currency(), old.count() + 1, credit, debit, credit.subtract(debit));
    }

    private static BankingCallException unavailable(String code) {
        return new BankingCallException(Status.UNAVAILABLE, code);
    }
}
