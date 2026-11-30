package com.minibank.deposit;
import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import com.minibank.deposit.DepositModels.Product;
@RestController @RequestMapping("/api/v1/deposits/products/manage")
public class DepositProductAdminController {
 private final DepositProductAdminService service;
 public DepositProductAdminController(DepositProductAdminService service){this.service=service;}
 public record Input(@NotBlank @Size(max=80) String name,@NotNull @DecimalMin("0.0000") @DecimalMax("100.0000") @Digits(integer=3,fraction=4) BigDecimal annualInterestRate,
  @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal minAmount,@Min(1) @Max(120) int termMonths,@NotNull Boolean active) {}
 @GetMapping public List<Product> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(page,size);}
 @PostMapping public ResponseEntity<Product> create(@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return ResponseEntity.status(201).body(service.create(input,jwt));}
 @PutMapping("/{id}") public Product update(@PathVariable UUID id,@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return service.update(id,input,jwt);}
 @PatchMapping("/{id}/deactivate") public Product deactivate(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){return service.deactivate(id,jwt);}
}
