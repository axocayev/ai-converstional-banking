package com.minibank.deposit;
import java.util.*;
import com.minibank.deposit.DepositModels.Product;
import org.springframework.jdbc.core.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@PreAuthorize("hasRole('ADMIN') and hasAuthority('PERM_products:manage') and hasAuthority('SCOPE_products:manage')")
public class DepositProductAdminService {
 private final JdbcTemplate jdbc;
 public DepositProductAdminService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 private final RowMapper<Product> mapper=(r,n)->new Product(r.getObject("id",UUID.class),r.getString("name"),r.getBigDecimal("annual_interest_rate"),r.getBigDecimal("min_amount"),r.getInt("term_months"),r.getBoolean("active"));
 public List<Product> list(int page,int size){check(page,size);return jdbc.query("select * from deposit_products order by name,id limit ? offset ?",mapper,size,page*size);}
 @Transactional public Product create(DepositProductAdminController.Input i,Jwt jwt){UUID id=UUID.randomUUID();jdbc.update("insert into deposit_products(id,name,annual_interest_rate,min_amount,term_months,active) values(?,?,?,?,?,?)",id,i.name().strip(),i.annualInterestRate(),i.minAmount(),i.termMonths(),i.active());audit(id,jwt,"CREATED");return one(id);}
 @Transactional public Product update(UUID id,DepositProductAdminController.Input i,Jwt jwt){if(jdbc.update("update deposit_products set name=?,annual_interest_rate=?,min_amount=?,term_months=?,active=? where id=?",i.name().strip(),i.annualInterestRate(),i.minAmount(),i.termMonths(),i.active(),id)==0)throw missing();audit(id,jwt,"UPDATED");return one(id);}
 @Transactional public Product deactivate(UUID id,Jwt jwt){if(jdbc.update("update deposit_products set active=false where id=?",id)==0)throw missing();audit(id,jwt,"DEACTIVATED");return one(id);}
 private Product one(UUID id){return jdbc.query("select * from deposit_products where id=?",mapper,id).stream().findFirst().orElseThrow(this::missing);}
 private DepositProblem missing(){return new DepositProblem(404,"PRODUCT_NOT_FOUND","Product not found");}
 private void check(int page,int size){if(page<0||size<1||size>50)throw new DepositProblem(400,"INVALID_PAGE","Invalid page");}
 private void audit(UUID id,Jwt jwt,String action){jdbc.update("insert into staff_product_audit(id,product_id,actor_subject,action,occurred_at) values(?,?,?,?,CURRENT_TIMESTAMP)",UUID.randomUUID(),id,jwt.getSubject(),action);}
}
