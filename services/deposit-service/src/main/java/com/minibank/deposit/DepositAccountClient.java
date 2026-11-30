package com.minibank.deposit;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
public interface DepositAccountClient {
 Eligibility eligibility(UUID id);
 Optional<Outcome> outcome(UUID operationId);
 void post(Application application,String customerBearer);
}
