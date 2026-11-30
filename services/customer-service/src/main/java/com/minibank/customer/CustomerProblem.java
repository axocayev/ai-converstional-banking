package com.minibank.customer;

import com.minibank.foundation.ApiProblem;

public class CustomerProblem extends ApiProblem {
    private CustomerProblem(int status, String code, String message) { super(status, code, message); }
    public static CustomerProblem invalidRoles() { return new CustomerProblem(400,"INVALID_ROLES","Only application roles can be assigned; self changes are not allowed"); }
    public static CustomerProblem invalidScope() { return new CustomerProblem(400,"INVALID_SCOPE","Scope must contain existing customers and target an operator"); }
    public static CustomerProblem adminUnavailable() { return new CustomerProblem(502,"IDENTITY_ADMIN_UNAVAILABLE","Identity administration is unavailable"); }
    public static CustomerProblem invalidSearch() { return new CustomerProblem(400, "INVALID_SEARCH", "Search needs 2–80 characters and a bounded page"); }
    public static CustomerProblem missing() { return new CustomerProblem(404, "CUSTOMER_NOT_FOUND", "Customer profile not found"); }
    public static CustomerProblem blocked() { return new CustomerProblem(403, "CUSTOMER_BLOCKED", "Customer is blocked"); }
    public static CustomerProblem exists() { return new CustomerProblem(409, "CUSTOMER_ALREADY_EXISTS", "Customer profile already exists"); }
    public static CustomerProblem emailInUse() { return new CustomerProblem(409, "CUSTOMER_EMAIL_IN_USE", "Email is already registered"); }
    public static CustomerProblem stale() { return new CustomerProblem(409, "CUSTOMER_VERSION_CONFLICT", "Customer changed; reload before retrying"); }
}
