package com.minibank.deposit;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DepositInterestTest {
 @Test void simpleInterestRoundsHalfUp(){assertEquals(new BigDecimal("1030.00"),DepositInterest.maturity(new BigDecimal("1000.00"),new BigDecimal("6.0000"),6));assertEquals(new BigDecimal("100.01"),DepositInterest.maturity(new BigDecimal("100.00"),new BigDecimal("0.0100"),6));}
 @Test void rejectsInvalidPrecisionAndTerm(){assertThrows(DepositProblem.class,()->DepositInterest.maturity(new BigDecimal("1.001"),new BigDecimal("6"),6));assertThrows(DepositProblem.class,()->DepositInterest.maturity(new BigDecimal("100"),new BigDecimal("6"),0));}
}
