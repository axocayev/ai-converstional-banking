package com.minibank.account;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    @Test void usesExactAznPrecisionAndNeverRounds() {
        assertEquals(new BigDecimal("1.20"),Money.amount(new BigDecimal("1.2")));
        for (String value : new String[]{"0","-1","1.001","1.230","100000000000000000.00"})
            assertThrows(AccountProblem.class,()->Money.amount(new BigDecimal(value)));
        assertEquals("UNSUPPORTED_CURRENCY",assertThrows(AccountProblem.class,()->Money.currency("USD")).code());
    }
    @Test void preventsOverdraftAndOverflow() {
        assertEquals("INSUFFICIENT_FUNDS",assertThrows(AccountProblem.class,()->Money.debit(Money.ZERO,new BigDecimal("0.01"))).code());
        assertEquals("BALANCE_LIMIT_EXCEEDED",assertThrows(AccountProblem.class,()->Money.credit(Money.MAX,new BigDecimal("0.01"))).code());
        assertEquals(Money.ZERO,Money.debit(new BigDecimal("0.10"),new BigDecimal("0.10")));
    }
}
