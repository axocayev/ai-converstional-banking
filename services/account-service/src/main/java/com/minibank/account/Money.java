package com.minibank.account;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Money {
    public static final BigDecimal ZERO = new BigDecimal("0.00");
    public static final BigDecimal MAX = new BigDecimal("99999999999999999.99");
    public static void currency(String currency) {
        if (!"AZN".equals(currency)) throw new AccountProblem(422, "UNSUPPORTED_CURRENCY", "Only AZN is supported");
    }
    public static BigDecimal amount(BigDecimal value) {
        if (value == null || value.scale() > 2 || value.signum() <= 0 || value.compareTo(MAX) > 0)
            throw new AccountProblem(400, "INVALID_AMOUNT", "Amount must be positive with at most two decimal places and 17 integer digits");
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
    public static BigDecimal debit(BigDecimal balance, BigDecimal amount) {
        var result = balance.subtract(amount);
        if (result.signum() < 0) throw new AccountProblem(409, "INSUFFICIENT_FUNDS", "Insufficient funds");
        return result.setScale(2, RoundingMode.UNNECESSARY);
    }
    public static BigDecimal credit(BigDecimal balance, BigDecimal amount) {
        var result = balance.add(amount);
        if (result.compareTo(MAX) > 0) throw new AccountProblem(409, "BALANCE_LIMIT_EXCEEDED", "Account balance limit exceeded");
        return result.setScale(2, RoundingMode.UNNECESSARY);
    }
    private Money() {}
}
