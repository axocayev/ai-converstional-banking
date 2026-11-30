package com.minibank.deposit;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @ConditionalOnProperty(name="minibank.deposits.reconciliation-enabled",havingValue="true",matchIfMissing=true)
public class DepositScheduler {
 private final DepositStore store;private final DepositFunding funding;
 public DepositScheduler(DepositStore store,DepositFunding funding){this.store=store;this.funding=funding;}
 @Scheduled(fixedDelayString="${minibank.deposits.reconcile-delay-ms:5000}") public void run(){
  for(UUID id:store.pending())try{funding.advance(id,null);}catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Deposit reconciliation unavailable applicationId={} failureType={}",id,e.getClass().getSimpleName());}
  store.mature();
 }
}
