package com.minibank.ai.knowledge.documents;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import com.minibank.security.testing.JwtFixture;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:knowledge-http;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs"})
@AutoConfigureMockMvc @Import(DocumentHttpTest.Keys.class)
class DocumentHttpTest {
    @TestConfiguration static class Keys {@Bean @Primary JwtDecoder fixtureDecoder(){return JwtFixture.decoder("ai-knowledge-service");}}
    @Autowired MockMvc mvc;
    @MockitoBean DocumentService service;
    @MockitoBean dev.langchain4j.model.embedding.EmbeddingModel model;
    String auth(String role,Set<String> permissions,Set<String> scopes){return "Bearer "+JwtFixture.token("actor",role,permissions,scopes,"minibank-api","internet-banking",Instant.now().plusSeconds(300));}
    String admin(){return auth("ADMIN",Set.of("knowledge:manage"),Set.of("knowledge:manage"));}
    @Test void onlyAdminsWithBothPermissionAndScopeMayIngestListDeleteOrReindex()throws Exception{
        for(String bearer:List.of(auth("CUSTOMER",Set.of("knowledge:manage"),Set.of("knowledge:manage")),auth("BANK_OPERATOR",Set.of("knowledge:manage"),Set.of("knowledge:manage")),auth("ADMIN",Set.of("knowledge:manage"),Set.of()),"Bearer "+JwtFixture.service("ai-orchestrator-service","ai-knowledge-service",Set.of("knowledge:manage")))){
            mvc.perform(get("/api/v1/knowledge/documents").header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(delete("/api/v1/knowledge/documents/"+UUID.randomUUID()).header("Authorization",bearer)).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/knowledge/documents/"+UUID.randomUUID()+"/reindex").header("Authorization",bearer).contentType("application/json").content("{\"expectedVersion\":1}")).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/knowledge/documents")).andExpect(status().isUnauthorized());verifyNoInteractions(service);
    }
    @Test void uploadRequiresValidMetadataAndDoesNotAcceptClientScanVerdict()throws Exception{
        var file=new MockMultipartFile("file","demo.md","text/markdown","# Demo\nPolicy".getBytes());
        var metadata=new MockMultipartFile("metadata","","application/json","{\"title\":\"Demo\",\"classification\":\"PUBLIC\",\"effectiveDate\":\"2026-01-01\",\"scanResult\":\"CLEAN\"}".getBytes());
        mvc.perform(multipart("/api/v1/knowledge/documents").file(file).file(metadata).header("Authorization",admin())).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void queryIsAuthenticatedAndBoundsInputsBeforeCallingModel()throws Exception{
        String token=auth("CUSTOMER",Set.of("knowledge:read"),Set.of("knowledge:read"));
        for(String body:List.of("{\"text\":\"\",\"limit\":5}","{\"text\":\"policy\",\"limit\":21}","{\"text\":\"policy\",\"limit\":5,\"classification\":\"RESTRICTED\"}"))
            mvc.perform(post("/api/v1/knowledge/query").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/knowledge/query").header("Authorization",auth("CUSTOMER",Set.of("knowledge:read"),Set.of())).contentType("application/json").content("{\"text\":\"policy\",\"limit\":5}")).andExpect(status().isForbidden());verifyNoInteractions(service);
    }
    @Test void validQueryReturnsOnlyServiceSnippets()throws Exception{
        when(service.query(any(),any())).thenReturn(List.of());
        mvc.perform(post("/api/v1/knowledge/query").header("Authorization",auth("CUSTOMER",Set.of("knowledge:read"),Set.of("knowledge:read"))).contentType("application/json").content("{\"text\":\"policy\",\"limit\":5,\"hybrid\":true}")).andExpect(status().isOk()).andExpect(content().json("[]"));
    }
}
