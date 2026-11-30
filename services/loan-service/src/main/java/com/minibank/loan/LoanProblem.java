package com.minibank.loan;

import com.minibank.foundation.ApiProblem;
public class LoanProblem extends ApiProblem {
    public LoanProblem(int status,String code,String message) { super(status,code,message); }
    static LoanProblem missing() { return new LoanProblem(404,"LOAN_APPLICATION_NOT_FOUND","Loan application not found"); }
}
