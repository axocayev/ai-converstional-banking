package com.minibank.ai.orchestrator;
import org.springframework.boot.health.contributor.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
@Component("model") @EnableScheduling
public class ModelHealth implements HealthIndicator {
 private final ConversationService conversations;private volatile boolean ready;
 public ModelHealth(ConversationService conversations){this.conversations=conversations;}
 @Scheduled(initialDelay=1000,fixedDelay=60000) public void verify(){
  try{conversations.verifyTools();ready=true;}
  catch(com.minibank.foundation.ApiProblem problem){if(!"AI_BUSY".equals(problem.code()))ready=false;/* Busy means the probe never ran; keep the last result. */}
  catch(Exception e){ready=false;}
 }
 public Health health(){return ready?Health.up().build():Health.down().withDetail("reason","Chat/tool capability probe not successful").build();}
}
