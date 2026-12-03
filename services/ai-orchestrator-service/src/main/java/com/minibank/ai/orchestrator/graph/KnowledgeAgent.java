package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Fail closed until an access-filtered knowledge retrieval service is configured. */
@Component
public class KnowledgeAgent implements SpecialistAgent {
 public Intent intent(){return Intent.KNOWLEDGE;}
 public String respond(BankingAgentState state){
  if(state.azerbaijani())
   return "Təsdiqlənmiş bank sənədləri hazırda əlçatan deyil. Şərtləri bankdan dəqiqləşdirin; cari məhsul məlumatları üçün məhsul kataloquna baxın.";
  return "Verified bank documents are currently unavailable, so I cannot answer this policy question reliably. Please check with the bank; use the product catalog for current product details.";
 }
}
