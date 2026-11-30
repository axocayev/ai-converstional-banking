package com.minibank.card;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/cards")
public class CardController {
    private final CardService cards;
    public CardController(CardService cards) { this.cards=cards; }
    @GetMapping("/products") public List<CardProductResponse> products(@AuthenticationPrincipal Jwt user) { return cards.products(user); }
    @PostMapping("/orders") public ResponseEntity<CardOrderResponse> order(@Valid @RequestBody CreateCardOrderRequest request,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@AuthenticationPrincipal Jwt user) {
        var result=cards.create(request,key,user);
        return ResponseEntity.created(URI.create("/api/v1/cards/orders/"+result.id())).body(result);
    }
    @GetMapping("/orders") public List<CardOrderResponse> orders(@AuthenticationPrincipal Jwt user) { return cards.orders(user); }
    @GetMapping("/orders/{id}") public CardOrderResponse order(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return cards.order(id,user); }
    @GetMapping public List<CardResponse> list(@AuthenticationPrincipal Jwt user) { return cards.cards(user); }
    @GetMapping("/{id}") public CardResponse get(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return cards.card(id,user); }
    @PostMapping("/{id}/activate") public CardResponse activate(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return cards.activate(id,user); }
    @GetMapping("/orders/review") public org.springframework.data.domain.Page<CardOrderResponse> review(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@AuthenticationPrincipal Jwt jwt) { return cards.review(page,size,jwt); }
    @PostMapping("/orders/{id}/approve") public CardOrderResponse approve(@PathVariable UUID id,@AuthenticationPrincipal Jwt operator) { return cards.approve(id,operator); }
    @PostMapping("/orders/{id}/reject") public CardOrderResponse reject(@PathVariable UUID id,@Valid @RequestBody RejectCardOrderRequest request,@AuthenticationPrincipal Jwt operator) { return cards.reject(id,request.reason(),operator); }
}
