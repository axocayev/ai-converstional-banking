package com.minibank.loan;

import java.util.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class LoanReceiptContractTest {
    @Test void positiveReceiptMustMatchApplicationOperationAndCreditLeg() {
        UUID operation=UUID.randomUUID(),application=UUID.randomUUID(),account=UUID.randomUUID();
        String payload="""
            {"operationId":"%s","applicationId":"%s","status":"POSTED","errorStatus":null,"errorCode":null,"errorMessage":null,
             "operation":{"operationId":"%s","referenceId":"%s","type":"LOAN_DISBURSEMENT","status":"POSTED","sourceBalance":null,"destinationBalance":"1000.00","createdAt":"2026-11-02T00:00:00Z",
              "entries":[{"id":"%s","operationId":"%s","accountId":"%s","direction":"CREDIT","amount":"1000.00","currency":"AZN","bookingTime":"2026-11-02T00:00:00Z","description":"Loan"}]}}
            """.formatted(operation,application,operation,application,UUID.randomUUID(),operation,account);
        var result=new ObjectMapper().readValue(payload,LoanAccountClient.Outcome.class);
        var work=new DisbursementWork(application,operation,account,new BigDecimal("1000.00"),"AZN","Loan","key",UUID.randomUUID());
        assertTrue(LoanDisbursementProcessor.terminal(work,result));
        assertFalse(LoanDisbursementProcessor.terminal(new DisbursementWork(application,operation,UUID.randomUUID(),work.amount(),"AZN","Loan","key",work.leaseId()),result));
        assertFalse(LoanDisbursementProcessor.terminal(new DisbursementWork(application,operation,account,new BigDecimal("1001.00"),"AZN","Loan","key",work.leaseId()),result));
    }
}
