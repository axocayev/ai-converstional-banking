package com.minibank.loan;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AnnuityCalculatorTest {
    @Test void calculatesKnownMonthlyAnnuityWithoutFloatingPoint() {
        assertEquals(new BigDecimal("88.85"),AnnuityCalculator.payment(new BigDecimal("1000.00"),new BigDecimal("12.0000"),12));
        assertEquals(new BigDecimal("2224.44"),AnnuityCalculator.payment(new BigDecimal("100000.00"),new BigDecimal("12.0000"),60));
        assertEquals(new BigDecimal("1010.00"),AnnuityCalculator.payment(new BigDecimal("1000.00"),new BigDecimal("12.0000"),1));
    }
    @Test void zeroInterestAndHalfCentUseExplicitHalfUpRounding() {
        assertEquals(new BigDecimal("333.33"),AnnuityCalculator.payment(new BigDecimal("1000.00"),BigDecimal.ZERO,3));
        assertEquals(new BigDecimal("500.01"),AnnuityCalculator.payment(new BigDecimal("1000.01"),BigDecimal.ZERO,2));
    }
    @Test void rejectsInvalidValuesRatherThanRoundingPrincipalOrUsingInvalidPeriods() {
        for(String amount:new String[]{"0","-1","1.001"}) assertThrows(LoanProblem.class,() -> AnnuityCalculator.payment(new BigDecimal(amount),BigDecimal.ONE,12));
        assertThrows(LoanProblem.class,() -> AnnuityCalculator.payment(BigDecimal.ONE,new BigDecimal("-1"),12));
        assertThrows(LoanProblem.class,() -> AnnuityCalculator.payment(BigDecimal.ONE,BigDecimal.ONE,0));
        assertThrows(LoanProblem.class,() -> AnnuityCalculator.payment(BigDecimal.ONE,BigDecimal.ONE,361));
    }
    @Test void handlesSmallRatesAndLongTermsWithPositiveFiniteResults() {
        var value=AnnuityCalculator.payment(new BigDecimal("100000.00"),new BigDecimal("0.0001"),360);
        assertTrue(value.compareTo(new BigDecimal("277.78"))>=0);assertEquals(2,value.scale());
    }
    @Test void rejectsAnInstallmentThatCannotFitTheMoneyColumn() {
        assertEquals("INSTALLMENT_LIMIT_EXCEEDED",assertThrows(LoanProblem.class,() -> AnnuityCalculator.payment(new BigDecimal("99999999999999999.99"),new BigDecimal("100.0000"),1)).code());
    }

}
