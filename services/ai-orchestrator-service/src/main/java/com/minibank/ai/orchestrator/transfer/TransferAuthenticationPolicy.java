package com.minibank.ai.orchestrator.transfer;

import java.math.BigDecimal;
import java.time.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.foundation.ApiProblem;

/** Deployment hook for the bank's step-up policy. No invented monetary threshold by default. */
@Component
public class TransferAuthenticationPolicy {
    private final BigDecimal threshold;private final String acr;private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public TransferAuthenticationPolicy(@Value("${AI_TRANSFER_STEP_UP_AMOUNT:0}") BigDecimal threshold,
            @Value("${AI_TRANSFER_REQUIRED_ACR:}") String acr){this(threshold,acr,Clock.systemUTC());}
    TransferAuthenticationPolicy(BigDecimal threshold,String acr,Clock clock){
        if(threshold.signum()<0||threshold.signum()>0&&acr.isBlank())throw new IllegalArgumentException("Step-up threshold requires a bank-approved ACR");
        this.threshold=threshold;this.acr=acr;this.clock=clock;
    }
    public void require(Jwt user,BigDecimal amount){
        if(threshold.signum()==0||amount.compareTo(threshold)<0)return;
        Object value=user.getClaims().get("auth_time");
        Instant authenticated=value instanceof Number n?Instant.ofEpochSecond(n.longValue()):null;
        if(!acr.equals(user.getClaimAsString("acr"))||authenticated==null||authenticated.isBefore(clock.instant().minusSeconds(300))||authenticated.isAfter(clock.instant().plusSeconds(30)))
            throw new ApiProblem(403,"ADDITIONAL_AUTHENTICATION_REQUIRED","Complete the bank's additional authentication and then confirm this same action");
    }
}
