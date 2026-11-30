package com.minibank.ai.orchestrator.graph;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MessageRedactorTest {
 @Test void removesCredentialAndLongNumberPatterns(){String result=MessageRedactor.redact("password=hunter2 Bearer abc.def.ghi card 4111 1111 1111 1111");assertFalse(result.contains("hunter2"));assertFalse(result.contains("abc.def.ghi"));assertFalse(result.contains("4111 1111"));}
 @Test void removesIdentifiersWithoutAlteringAmounts(){String result=MessageRedactor.redact("Account cd24b69e-00d9-48e8-93c9-652829e8cbe1 amount 300.00 AZN");assertTrue(result.contains("[REDACTED ID]"));assertTrue(result.contains("300.00 AZN"));}
}
