package com.minibank.account;

import com.minibank.foundation.ApiProblem;

public class AccountProblem extends ApiProblem {
    public AccountProblem(int status, String code, String message) { super(status, code, message); }
    static AccountProblem missing() { return new AccountProblem(404, "ACCOUNT_NOT_FOUND", "Account not found"); }
    static AccountProblem conflict() { return new AccountProblem(409, "IDEMPOTENCY_CONFLICT", "Operation ID, idempotency key or request does not match the original posting"); }
}
