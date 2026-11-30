package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Explicit read-only mock agent for AI-02; does not access any banking endpoint. */
@Component
public class DepositAgent implements SpecialistAgent {
 public Intent intent(){return Intent.DEPOSIT;}
 public String respond(BankingAgentState state){return "Deposit agent selected. No deposit has been opened or funded.";}
}
