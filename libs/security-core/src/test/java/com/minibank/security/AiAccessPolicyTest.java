package com.minibank.security;
import org.junit.jupiter.api.Test;
import java.util.Set;
import com.minibank.security.testing.JwtFixture;
import static org.junit.jupiter.api.Assertions.*;
class AiAccessPolicyTest {
 @Test void permitsCustomerChatButRejectsInternalServiceTokensAndUnknownRoutes(){var decoder=JwtFixture.decoder("ai-orchestrator-service");var user=decoder.decode(JwtFixture.customer("alice"));assertTrue(AccessPolicy.allow(user,"POST","/api/v1/ai/chat",false));assertTrue(AccessPolicy.allow(user,"GET","/api/v1/ai/health",false));assertFalse(AccessPolicy.allow(user,"DELETE","/api/v1/ai/chat",false));assertFalse(AccessPolicy.allow(user,"POST","/api/v1/ai/execute-transfer",false));var service=decoder.decode(JwtFixture.service("account-service","ai-orchestrator-service",Set.of()));assertFalse(AccessPolicy.allow(service,"POST","/api/v1/ai/chat",true));}
}
