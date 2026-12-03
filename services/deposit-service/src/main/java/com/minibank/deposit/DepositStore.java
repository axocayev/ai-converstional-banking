package com.minibank.deposit;
import java.math.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
@Service
public class DepositStore {
 private final JdbcTemplate jdbc;private final TransactionTemplate tx;
 public DepositStore(JdbcTemplate jdbc,org.springframework.transaction.PlatformTransactionManager manager) {this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);}
 private static final RowMapper<Product> PRODUCT=(r,n)->new Product(r.getObject("id",UUID.class),r.getString("name"),r.getBigDecimal("annual_interest_rate"),r.getBigDecimal("min_amount"),r.getInt("term_months"),r.getBoolean("active"));
 private static final RowMapper<Application> APP=(r,n)->new Application(r.getObject("id",UUID.class),r.getObject("customer_id",UUID.class),r.getObject("source_account_id",UUID.class),r.getObject("product_id",UUID.class),r.getBigDecimal("amount"),r.getBigDecimal("annual_interest_rate"),r.getInt("term_months"),r.getBigDecimal("expected_maturity_balance"),r.getString("status"),r.getObject("operation_id",UUID.class),r.getObject("liability_id",UUID.class),r.getObject("deposit_account_id",UUID.class),r.getTimestamp("created_at").toInstant(),r.getTimestamp("funded_at")==null?null:r.getTimestamp("funded_at").toInstant(),r.getString("error_code"));
 private static final RowMapper<Account> ACCOUNT=(r,n)->new Account(r.getObject("id",UUID.class),r.getObject("application_id",UUID.class),r.getObject("customer_id",UUID.class),r.getBigDecimal("principal"),r.getBigDecimal("annual_interest_rate"),r.getDate("opening_date").toLocalDate(),r.getDate("maturity_date").toLocalDate(),r.getBigDecimal("expected_maturity_balance"),r.getString("status"));
 public List<Product> products(){return jdbc.query("select * from deposit_products where active=true order by min_amount,id",PRODUCT);}
 public Product product(UUID id){return jdbc.query("select * from deposit_products where id=? and active=true",PRODUCT,id).stream().findFirst().orElseThrow(()->new DepositProblem(404,"PRODUCT_NOT_FOUND","Active deposit product not found"));}
 public Application create(String subject,UUID customer,Request request,String key,Product product) {
  return tx.execute(s->{
   if(isPostgres())jdbc.queryForList("select pg_advisory_xact_lock(?)",LockKey.of(subject+":"+key));
   var existing=jdbc.query("select * from deposit_applications where owner_subject=? and idempotency_key=?",APP,subject,key).stream().findFirst();
   if(existing.isPresent()) {var a=existing.get();if(!a.customerId().equals(customer)||!a.productId().equals(request.productId())||!a.sourceAccountId().equals(request.sourceAccountId())||a.amount().compareTo(request.amount())!=0||a.termMonths()!=request.termMonths())throw new DepositProblem(409,"IDEMPOTENCY_CONFLICT","Key already used for different deposit terms");return a;}
   var id=UUID.randomUUID();var operation=UUID.randomUUID();var now=Timestamp.from(Instant.now());var maturity=DepositInterest.maturity(request.amount(),product.annualInterestRate(),product.termMonths());
   jdbc.update("insert into deposit_applications(id,owner_subject,customer_id,source_account_id,product_id,amount,annual_interest_rate,term_months,expected_maturity_balance,status,idempotency_key,operation_id,created_at,updated_at,next_attempt_at) values(?,?,?,?,?,?,?,?,?,'REQUESTED',?,?,?,?,?)",
    id,subject,customer,request.sourceAccountId(),request.productId(),request.amount(),product.annualInterestRate(),product.termMonths(),maturity,key,operation,now,now,now);
   return application(id,customer);
  });
 }
 private boolean isPostgres(){return jdbc.execute((java.sql.Connection c)->c.getMetaData().getDatabaseProductName().equalsIgnoreCase("PostgreSQL"));}
 public Optional<Application> findByKey(String subject,String key){return jdbc.query("select * from deposit_applications where owner_subject=? and idempotency_key=?",APP,subject,key).stream().findFirst();}
 public Application application(UUID id,UUID customer){return jdbc.query("select * from deposit_applications where id=? and customer_id=?",APP,id,customer).stream().findFirst().orElseThrow(DepositProblem::missing);}
 public Application work(UUID id){return jdbc.query("select * from deposit_applications where id=?",APP,id).stream().findFirst().orElseThrow(DepositProblem::missing);}
 public List<Application> applications(UUID customer,int limit,int offset){return jdbc.query("select * from deposit_applications where customer_id=? order by created_at desc,id desc limit ? offset ?",APP,customer,limit,offset);}
 public List<Account> accounts(UUID customer,int limit,int offset){return jdbc.query("select * from deposit_accounts where customer_id=? order by created_at desc,id desc limit ? offset ?",ACCOUNT,customer,limit,offset);}
 public Account account(UUID id,UUID customer){return jdbc.query("select * from deposit_accounts where id=? and customer_id=?",ACCOUNT,id,customer).stream().findFirst().orElseThrow(DepositProblem::missing);}
 public List<UUID> pending(){return jdbc.queryForList("select id from deposit_applications where (status='REQUESTED' or (status='FUNDED' and deposit_account_id is null)) and next_attempt_at<=? order by next_attempt_at,id limit 20",UUID.class,Timestamp.from(Instant.now()));}
 public void defer(UUID id){jdbc.update("update deposit_applications set next_attempt_at=?,updated_at=? where id=? and status='REQUESTED'",Timestamp.from(Instant.now().plusSeconds(5)),Timestamp.from(Instant.now()),id);}
 public void failed(UUID id,String code){tx.executeWithoutResult(s->jdbc.update("update deposit_applications set status='FAILED',error_code=?,updated_at=? where id=? and status='REQUESTED'",code,Timestamp.from(Instant.now()),id));}
 public void fundedAndActivate(UUID id,Outcome receipt) {
  tx.executeWithoutResult(s->{var a=work(id);if("FAILED".equals(a.status()))throw new IllegalStateException("A failed application cannot be funded");
   if("REQUESTED".equals(a.status()))jdbc.update("update deposit_applications set status='FUNDED',liability_id=?,funded_at=?,updated_at=? where id=? and status='REQUESTED'",receipt.liabilityCredit().liabilityId(),Timestamp.from(receipt.liabilityCredit().bookingTime()),Timestamp.from(Instant.now()),id);
  });
  activate(id);
 }
 public void activate(UUID id) {
  tx.executeWithoutResult(s->{var rows=jdbc.query("select * from deposit_applications where id=? for update",APP,id);if(rows.isEmpty())return;var a=rows.getFirst();if(!"FUNDED".equals(a.status())||a.depositAccountId()!=null)return;
   var opened=a.fundedAt().atZone(ZoneOffset.UTC).toLocalDate();var maturity=opened.plusMonths(a.termMonths());var depositId=UUID.randomUUID();var now=Timestamp.from(Instant.now());var status=maturity.isAfter(LocalDate.now(ZoneOffset.UTC))?"ACTIVE":"MATURED";
   jdbc.update("insert into deposit_accounts(id,customer_id,application_id,principal,annual_interest_rate,opening_date,maturity_date,expected_maturity_balance,status,created_at) values(?,?,?,?,?,?,?,?,?,?)",depositId,a.customerId(),id,a.amount(),a.annualInterestRate(),java.sql.Date.valueOf(opened),java.sql.Date.valueOf(maturity),a.expectedMaturityBalance(),status,now);
   jdbc.update("update deposit_applications set deposit_account_id=?,activated_at=?,updated_at=? where id=?",depositId,now,now,id);
   String payload="{\"eventType\":\"DepositOpened\",\"applicationId\":\""+id+"\",\"depositAccountId\":\""+depositId+"\",\"customerId\":\""+a.customerId()+"\",\"principal\":\""+a.amount()+"\",\"currency\":\"AZN\"}";
   jdbc.update("insert into deposit_outbox(id,application_id,event_type,payload,created_at,next_attempt_at) values(?,?,'DepositOpened',?,?,?)",UUID.randomUUID(),id,payload,now,now);
  });
 }
 public void mature(){jdbc.update("update deposit_accounts set status='MATURED' where status='ACTIVE' and maturity_date<=?",java.sql.Date.valueOf(LocalDate.now(ZoneOffset.UTC)));}
}
