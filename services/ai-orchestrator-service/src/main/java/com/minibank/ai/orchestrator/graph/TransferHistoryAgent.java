package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** History is read by the tool node; this text applies when no banking tools are bound. */
@Component
public class TransferHistoryAgent implements SpecialistAgent {
 public Intent intent(){return Intent.TRANSFER_HISTORY;}
 public String respond(BankingAgentState state){return "Transfer history requires authenticated read-only banking tools.";}
}
