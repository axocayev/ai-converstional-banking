package com.minibank.loan;

import java.util.*;
import java.math.BigDecimal;
import com.minibank.foundation.*;
import com.minibank.security.AccessPolicy;
import com.minibank.security.StaffScope;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
@Service
public class LoanService {
 private final LoanProductRepository products;private final LoanApplicationRepository applications;private final LoanRepository loans;
 private final LoanAuditRepository audit;private final CustomerAccess customers;private final CustomerIdentityResolver identities;private final CustomerEligibilityClient eligibility;
 private final LoanAccountClient accounts;private final LoanTransactions transactions;private final LoanDisbursementProcessor processor;
 public LoanService(LoanProductRepository products,LoanApplicationRepository applications,LoanRepository loans,LoanAuditRepository audit,CustomerAccess customers,
        CustomerIdentityResolver identities,CustomerEligibilityClient eligibility,LoanAccountClient accounts,LoanTransactions transactions,LoanDisbursementProcessor processor) {
    this.products=products;this.applications=applications;this.loans=loans;this.audit=audit;this.customers=customers;this.identities=identities;this.eligibility=eligibility;
    this.accounts=accounts;this.transactions=transactions;this.processor=processor;
 }
 static Pageable page(int page,int size,boolean ascending) {
    if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) throw new LoanProblem(400,"INVALID_PAGE","Page must be nonnegative, size between 1 and 100, and offset within the supported range");
    return PageRequest.of(page,size,Sort.by(ascending?Sort.Direction.ASC:Sort.Direction.DESC,"createdAt","id"));
 }
 public LoanPage<LoanProductResponse> products(Jwt user,int page,int size) {
    customers.requireCustomer(user);page(page,size,false);return LoanPage.from(products.findByActiveTrue(PageRequest.of(page,size,Sort.by("name","id"))).map(LoanProductResponse::from));
 }
 public LoanApplicationResponse submit(CreateLoanApplicationRequest request,String key,Jwt user) {
    if(key==null || !key.matches("[A-Za-z0-9._:-]{1,128}")) throw new LoanProblem(400,"INVALID_IDEMPOTENCY_KEY","An Idempotency-Key of 1–128 ASCII letters, digits, dot, underscore, colon or hyphen is required");
    if(request.amount().scale()>2 || request.amount().signum()<=0 || request.amount().compareTo(new BigDecimal("99999999999999999.99"))>0) throw new LoanProblem(400,"INVALID_LOAN_AMOUNT","Invalid loan precision or amount");
    UUID customer=customers.requireCustomer(user);var prior=applications.findByOwnerSubjectAndIdempotencyKey(user.getSubject(),key);
    if(prior.isPresent()) {LoanTransactions.requireSame(prior.get(),request,customer);return LoanApplicationResponse.from(prior.get());}
    var product=products.findById(request.productId()).orElseThrow(() -> new LoanProblem(404,"LOAN_PRODUCT_NOT_FOUND","Loan product not found"));product.validate(request.amount(),request.termMonths());
    requireAccount(request.disbursementAccountId(),customer);return transactions.submit(request,key,user.getSubject(),customer);
 }
 private void requireAccount(UUID id,UUID customer) {
    var account=accounts.eligibility(id);
    if(!customer.equals(account.customerId())) throw new LoanProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
    if(!"ACTIVE".equals(account.status())) throw new LoanProblem(409,"ACCOUNT_INACTIVE","Disbursement account must be active");
    if(!"AZN".equals(account.currency())) throw new LoanProblem(422,"UNSUPPORTED_CURRENCY","Disbursement account must use AZN");
 }
 private LoanApplication owned(UUID id,Jwt user) { return applications.findByIdAndOwnerSubjectAndCustomerId(id,user.getSubject(),customers.requireCustomer(user)).orElseThrow(LoanProblem::missing); }
 public LoanApplicationResponse application(UUID id,Jwt user) { return LoanApplicationResponse.from(owned(id,user)); }
 public LoanPage<LoanApplicationResponse> applications(Jwt user,int page,int size) { return LoanPage.from(applications.findByOwnerSubjectAndCustomerId(user.getSubject(),customers.requireCustomer(user),page(page,size,false)).map(LoanApplicationResponse::from)); }
 public LoanPage<LoanResponse> loans(Jwt user,int page,int size) { return LoanPage.from(loans.findByOwnerSubjectAndCustomerId(user.getSubject(),customers.requireCustomer(user),page(page,size,false)).map(LoanResponse::from)); }
 public LoanResponse loan(UUID id,Jwt user) { return LoanResponse.from(loans.findByIdAndOwnerSubjectAndCustomerId(id,user.getSubject(),customers.requireCustomer(user)).orElseThrow(() -> new LoanProblem(404,"LOAN_NOT_FOUND","Loan not found"))); }
 @PreAuthorize("((hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_loans:approve') and hasAuthority('SCOPE_loans:approve')) or (hasRole('BANK_OPERATOR') and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review'))")
 public LoanPage<LoanApplicationResponse> review(ApplicationStatus status,int page,int size,Jwt jwt) {
    var pageable=page(page,size,true);
    if(AccessPolicy.permit(jwt,"ADMIN","customers:read")) return LoanPage.from(applications.findByStatus(status,pageable).map(LoanApplicationResponse::from));
    var ids=StaffScope.assigned(jwt);
    return LoanPage.from((ids.isEmpty()?Page.<LoanApplication>empty(pageable):applications.findByStatusAndCustomerIdIn(status,ids,pageable)).map(LoanApplicationResponse::from));
 }
 @PreAuthorize("((hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_loans:approve') and hasAuthority('SCOPE_loans:approve')) or (hasRole('BANK_OPERATOR') and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review'))")
 public LoanApplicationResponse reviewOne(UUID id,Jwt jwt) { var a=applications.findById(id).orElseThrow(LoanProblem::missing);StaffScope.require(jwt,a.getCustomerId());return LoanApplicationResponse.from(a); }
 public LoanPage<LoanAuditResponse> audit(UUID id,Jwt user,int page,int size) {
    if(!AccessPolicy.loanReviewer(user) && AccessPolicy.customer(user)) owned(id,user);else if(!AccessPolicy.loanReviewer(user)) throw new org.springframework.security.access.AccessDeniedException("Review authority required");
    var target=applications.findById(id).orElseThrow(LoanProblem::missing);
    if(AccessPolicy.loanReviewer(user)) StaffScope.require(user,target.getCustomerId());
    return LoanPage.from(audit.findByApplicationId(id,page(page,size,true)).map(LoanAuditResponse::from));
 }
 @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_loans:approve') and hasAuthority('SCOPE_loans:approve')")
 public LoanApplicationResponse approve(UUID id,Jwt operator) {
    var application=applications.findById(id).orElseThrow(LoanProblem::missing);StaffScope.require(operator,application.getCustomerId());
    if(application.getStatus()==ApplicationStatus.SUBMITTED) {
        UUID canonical=identities.resolve(application.getOwnerSubject());
        if(!canonical.equals(application.getCustomerId())) throw new LoanProblem(409,"CUSTOMER_IDENTITY_CONFLICT","Customer identity changed");
        eligibility.requireEligible(canonical);requireAccount(application.getDisbursementAccountId(),canonical);
        if(!products.findById(application.getProductId()).orElseThrow().isActive()) throw new LoanProblem(409,"LOAN_PRODUCT_UNAVAILABLE","Product is no longer offered");
    }
    transactions.approve(id,operator.getSubject());processor.advance(id);return LoanApplicationResponse.from(applications.findById(id).orElseThrow());
 }
 @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_loans:approve') and hasAuthority('SCOPE_loans:approve')")
 public LoanApplicationResponse reject(UUID id,String reason,Jwt operator) { StaffScope.require(operator,applications.findById(id).orElseThrow(LoanProblem::missing).getCustomerId());transactions.reject(id,operator.getSubject(),reason);return LoanApplicationResponse.from(applications.findById(id).orElseThrow()); }
}
