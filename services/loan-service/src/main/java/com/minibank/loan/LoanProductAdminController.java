package com.minibank.loan;

import java.math.BigDecimal;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/loans/products/manage")
public class LoanProductAdminController {
 private final LoanProductAdminService service;
 public LoanProductAdminController(LoanProductAdminService service){this.service=service;}
 public record Input(@NotBlank @Size(max=80) String name,@NotNull @DecimalMin("0.0000") @DecimalMax("100.0000") @Digits(integer=5,fraction=4) BigDecimal annualInterestRate,
  @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal minAmount,@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal maxAmount,
  @Min(1) @Max(360) int minTermMonths,@Min(1) @Max(360) int maxTermMonths,@NotNull Boolean active) {}
 @GetMapping public Page<LoanProductResponse> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(page,size);}
 @PostMapping public ResponseEntity<LoanProductResponse> create(@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return ResponseEntity.status(201).body(service.create(input,jwt));}
 @PutMapping("/{id}") public LoanProductResponse update(@PathVariable UUID id,@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return service.update(id,input,jwt);}
 @PatchMapping("/{id}/deactivate") public LoanProductResponse deactivate(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){return service.deactivate(id,jwt);}
}
