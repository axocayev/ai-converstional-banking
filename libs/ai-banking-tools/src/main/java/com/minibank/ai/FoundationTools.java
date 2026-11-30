package com.minibank.ai;
import dev.langchain4j.agent.tool.Tool;
/** No customer data or financial side effects are exposed in AI-01. */
public class FoundationTools {
 @Tool("Returns the supported demo currency; no financial operation is performed")
 public String demoCurrency(){return "AZN";}
}
