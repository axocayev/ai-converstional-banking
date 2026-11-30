package com.minibank.loan;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.net.URI;
import com.minibank.foundation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/loans")
public class LoanController {
 private final LoanService loans;
 public LoanController(LoanService loans) { this.loans=loans; }
 @GetMapping("/products") public LoanPage<LoanProductResponse> products(@AuthenticationPrincipal Jwt user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return loans.products(user,page,size); }
 @PostMapping("/applications") public ResponseEntity<LoanApplicationResponse> submit(@Valid @RequestBody CreateLoanApplicationRequest request,@RequestHeader(value="Idempotency-Key",required=false) String key,@AuthenticationPrincipal Jwt user) {
    var result=loans.submit(request,key,user);return ResponseEntity.created(URI.create("/api/v1/loans/applications/"+result.id())).body(result);
 }
 @GetMapping("/applications") public LoanPage<LoanApplicationResponse> applications(@AuthenticationPrincipal Jwt user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return loans.applications(user,page,size); }
 @GetMapping("/applications/{id}") public LoanApplicationResponse application(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return loans.application(id,user); }
 @GetMapping public LoanPage<LoanResponse> list(@AuthenticationPrincipal Jwt user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return loans.loans(user,page,size); }
 @GetMapping("/{id}") public LoanResponse get(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return loans.loan(id,user); }
 @GetMapping("/applications/review") public LoanPage<LoanApplicationResponse> review(@RequestParam(defaultValue="SUBMITTED") ApplicationStatus status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@AuthenticationPrincipal Jwt jwt) { return loans.review(status,page,size,jwt); }
 @GetMapping("/applications/{id}/review") public LoanApplicationResponse reviewOne(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) { return loans.reviewOne(id,jwt); }
 @GetMapping("/applications/{id}/audit") public LoanPage<LoanAuditResponse> audit(@PathVariable UUID id,@AuthenticationPrincipal Jwt user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return loans.audit(id,user,page,size); }
 @PostMapping("/applications/{id}/approve") public ResponseEntity<?> approve(@PathVariable UUID id,@AuthenticationPrincipal Jwt user,HttpServletRequest servlet) {
    var result=loans.approve(id,user);var location=URI.create("/api/v1/loans/applications/"+id+"/review");
    if(result.disbursementStatus()==DisbursementStatus.FAILED) return ResponseEntity.status(409).location(location).body(ApiError.of(409,result.failureCode(),"Approval retained; disbursement was rejected",servlet.getRequestURI(),(String)servlet.getAttribute(CorrelationFilter.HEADER),Map.of()));
    return ResponseEntity.status(result.disbursementStatus()==DisbursementStatus.PENDING?202:200).location(location).body(result);
 }
 @PostMapping("/applications/{id}/reject") public LoanApplicationResponse reject(@PathVariable UUID id,@Valid @RequestBody RejectLoanRequest request,@AuthenticationPrincipal Jwt user) { return loans.reject(id,request.reason(),user); }
}
