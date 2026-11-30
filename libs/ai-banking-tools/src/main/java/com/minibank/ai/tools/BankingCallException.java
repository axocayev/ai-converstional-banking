package com.minibank.ai.tools;
import com.minibank.ai.BankingContracts.Status;
public final class BankingCallException extends RuntimeException {
 private final Status status;private final String code;
 public BankingCallException(Status status,String code){super("Banking API request could not be completed");this.status=status;this.code=code;}
 public Status status(){return status;} public String code(){return code;}
}
