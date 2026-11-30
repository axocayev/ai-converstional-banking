package com.minibank.ai.tools;
import java.util.*;
import org.springframework.security.oauth2.jwt.Jwt;
/** Created only by the trusted resolver; credentials never enter tool arguments or graph state. */
public final class CustomerContext {
 private final Jwt user;private final UUID customer;private final String correlation;
 CustomerContext(Jwt user,UUID customer,String correlation){this.user=Objects.requireNonNull(user);this.customer=Objects.requireNonNull(customer);this.correlation=Objects.requireNonNull(correlation);}
 Jwt user(){return user;}
 public UUID customerId(){return customer;}
 public String correlationId(){return correlation;}
 @Override public String toString(){return "CustomerContext[redacted]";}
}
