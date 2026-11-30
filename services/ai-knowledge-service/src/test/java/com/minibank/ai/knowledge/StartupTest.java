package com.minibank.ai.knowledge;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:ai_knowledge;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid/realms/minibank","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs"})
class StartupTest {
 @MockitoBean dev.langchain4j.model.embedding.EmbeddingModel model;
 @Test void startsWithLiquibaseAndIndependentSecurityConfiguration() {}
}
