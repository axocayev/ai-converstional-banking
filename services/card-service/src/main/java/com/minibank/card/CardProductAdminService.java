package com.minibank.card;

import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@PreAuthorize("hasRole('ADMIN') and hasAuthority('PERM_products:manage') and hasAuthority('SCOPE_products:manage')")
public class CardProductAdminService {
 private final CardProductRepository products;private final JdbcTemplate jdbc;
 public CardProductAdminService(CardProductRepository products,JdbcTemplate jdbc){this.products=products;this.jdbc=jdbc;}
 public Page<CardProductResponse> list(int page,int size){check(page,size);return products.findAll(PageRequest.of(page,size,Sort.by("name","id"))).map(CardProductResponse::from);}
 @Transactional public CardProductResponse create(CardProductAdminController.Input input,Jwt jwt){
  var product=products.saveAndFlush(new CardProduct(UUID.randomUUID(),input.name().strip(),input.annualFee(),input.active()));audit(product.getId(),jwt,"CREATED");return CardProductResponse.from(product);
 }
 @Transactional public CardProductResponse update(UUID id,CardProductAdminController.Input input,Jwt jwt){
  var product=products.findById(id).orElseThrow(()->new CardProblem(404,"CARD_PRODUCT_NOT_FOUND","Card product not found"));
  product.update(input.name().strip(),input.annualFee(),input.active());products.flush();audit(id,jwt,"UPDATED");return CardProductResponse.from(product);
 }
 @Transactional public CardProductResponse deactivate(UUID id,Jwt jwt){
  var product=products.findById(id).orElseThrow(()->new CardProblem(404,"CARD_PRODUCT_NOT_FOUND","Card product not found"));
  product.deactivate();products.flush();audit(id,jwt,"DEACTIVATED");return CardProductResponse.from(product);
 }
 private void audit(UUID id,Jwt jwt,String action){jdbc.update("insert into staff_product_audit(id,product_id,actor_subject,action,occurred_at) values(?,?,?,?,CURRENT_TIMESTAMP)",UUID.randomUUID(),id,jwt.getSubject(),action);}
 private void check(int page,int size){if(page<0||size<1||size>50)throw new CardProblem(400,"INVALID_PAGE","Invalid page");}
}
