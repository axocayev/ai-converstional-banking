package com.minibank.deposit;
import com.minibank.foundation.ApiProblem;
public class DepositProblem extends ApiProblem {
 public DepositProblem(int status,String code,String message) {super(status,code,message);}
 static DepositProblem missing() {return new DepositProblem(404,"DEPOSIT_NOT_FOUND","Deposit not found");}
}
