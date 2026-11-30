package com.minibank.loan;

import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@PreAuthorize("hasRole('ADMIN') and hasAuthority('PERM_products:manage') and hasAuthority('SCOPE_products:manage')")
public class LoanProductAdminService {
 private final LoanProductRepository products;private final JdbcTemplate jdbc;
 public LoanProductAdminService(LoanProductRepository products,JdbcTemplate jdbc){this.products=products;this.jdbc=jdbc;}
 public Page<LoanProductResponse> list(int page,int size){check(page,size);return products.findAll(PageRequest.of(page,size,Sort.by("name","id"))).map(LoanProductResponse::from);}
 @Transactional public LoanProductResponse create(LoanProductAdminController.Input input,Jwt jwt){validate(input);var p=products.saveAndFlush(new LoanProduct(UUID.randomUUID(),input));audit(p.getId(),jwt,"CREATED");return LoanProductResponse.from(p);}
 @Transactional public LoanProductResponse update(UUID id,LoanProductAdminController.Input input,Jwt jwt){validate(input);var p=products.findById(id).orElseThrow(()->new LoanProblem(404,"LOAN_PRODUCT_NOT_FOUND","Product not found"));p.update(input);products.flush();audit(id,jwt,"UPDATED");return LoanProductResponse.from(p);}
 @Transactional public LoanProductResponse deactivate(UUID id,Jwt jwt){var p=products.findById(id).orElseThrow(()->new LoanProblem(404,"LOAN_PRODUCT_NOT_FOUND","Product not found"));p.deactivate();products.flush();audit(id,jwt,"DEACTIVATED");return LoanProductResponse.from(p);}
 private void validate(LoanProductAdminController.Input i){if(i.maxAmount().compareTo(i.minAmount())<0||i.maxTermMonths()<i.minTermMonths())throw new LoanProblem(400,"INVALID_PRODUCT_RANGE","Maximum must be at least minimum");}
 private void audit(UUID id,Jwt jwt,String action){jdbc.update("insert into staff_product_audit(id,product_id,actor_subject,action,occurred_at) values(?,?,?,?,CURRENT_TIMESTAMP)",UUID.randomUUID(),id,jwt.getSubject(),action);}
 private void check(int page,int size){if(page<0||size<1||size>50)throw new LoanProblem(400,"INVALID_PAGE","Invalid page");}
}
