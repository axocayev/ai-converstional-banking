package com.minibank.deposit;
import java.net.URI;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/deposits")
public class DepositController {
 private final DepositService service;public DepositController(DepositService service){this.service=service;}
 @GetMapping("/products") public List<Product> products(@AuthenticationPrincipal Jwt jwt){return service.products(jwt);}
 @PostMapping("/applications") public ResponseEntity<Application> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Request request,@RequestHeader("Idempotency-Key") String key){
  var a=service.create(jwt,request,key);
  if("FAILED".equals(a.status())) throw new DepositProblem("INSUFFICIENT_FUNDS".equals(a.errorCode())||"ACCOUNT_INACTIVE".equals(a.errorCode())?409:400,
    a.errorCode()==null?"DEPOSIT_FUNDING_FAILED":a.errorCode(),"Deposit funding was rejected; check the application for details");
  return ResponseEntity.status(a.depositAccountId()==null?202:201).location(URI.create("/api/v1/deposits/applications/"+a.id())).body(a);
 }
 @GetMapping("/applications") public List<Application> applications(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size){return service.applications(jwt,page,size);}
 @GetMapping("/applications/{id}") public Application application(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.application(jwt,id);}
 @GetMapping("/staff") public List<Application> staff(@AuthenticationPrincipal Jwt jwt,@RequestParam UUID customerId,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(50) int size){return service.staff(customerId,page,size,jwt);}
 @GetMapping public List<Account> deposits(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size){return service.deposits(jwt,page,size);}
 @GetMapping("/{id}") public Account deposit(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.deposit(jwt,id);}
}
