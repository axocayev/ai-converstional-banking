package com.minibank.ai.orchestrator.graph;
import com.minibank.ai.BankingContracts.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LoanDisplayTest {
 @Test void rendersActualLoanValuesWithoutJsonOrIdentifiers(){var id=UUID.randomUUID();var loan=new Loan(id,new BigDecimal("10000.00"),new BigDecimal("10000.00"),new BigDecimal("12.0000"),"ACTIVE");var text=LoanDisplay.format(new Result<>(Status.OK,"OK",new Loans(List.of(loan),0,10,1)),"my loan");assertTrue(text.contains("Principal: 10000.00 AZN"));assertTrue(text.contains("Remaining balance: 10000.00 AZN"));assertTrue(text.contains("Annual interest rate: 12%"));assertFalse(text.contains(id.toString()));assertFalse(text.contains("{"));}
 @Test void handlesEmptyAndUnavailable(){assertEquals("You have no loans.",LoanDisplay.format(new Result<>(Status.OK,"OK",new Loans(List.of(),0,10,0)),"my loans"));assertEquals("Loan information is currently unavailable.",LoanDisplay.format(new Result<>(Status.UNAVAILABLE,"SECRET_DETAIL",null),"loan"));}
}
