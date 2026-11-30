package com.minibank.card;

import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/cards/products/manage")
public class CardProductAdminController {
 private final CardProductAdminService service;
 public CardProductAdminController(CardProductAdminService service){this.service=service;}
 public record Input(@NotBlank @Size(max=80) String name,@NotNull @DecimalMin("0.00") @Digits(integer=17,fraction=2) BigDecimal annualFee,@NotNull Boolean active) {}
 @GetMapping public Page<CardProductResponse> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(page,size);}
 @PostMapping public ResponseEntity<CardProductResponse> create(@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return ResponseEntity.status(201).body(service.create(input,jwt));}
 @PutMapping("/{id}") public CardProductResponse update(@PathVariable UUID id,@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt jwt){return service.update(id,input,jwt);}
 @PatchMapping("/{id}/deactivate") public CardProductResponse deactivate(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt){return service.deactivate(id,jwt);}
}
