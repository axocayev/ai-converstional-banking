package com.minibank.foundation;
import java.io.IOException;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import com.minibank.security.*;
/** Two independently verified Keycloak credentials; applies only to the exact AI route allowlist. */
public class AiDelegationFilter extends OncePerRequestFilter {
 public static final String HEADER="X-Customer-Authorization";
 public record Grant(String target,String scope,String permission) {}
 public static Grant grant(String method,String path){
  if(method.equals("GET")){
   if(path.equals("/api/v1/transfers")||path.equals("/api/v1/transfers/by-idempotency-key")||path.matches("/api/v1/transfers/operations/[0-9a-fA-F-]{36}"))return new Grant("transfer-service","ai:transfers:create","transfers:create");
   if(path.equals("/api/v1/me"))return new Grant("customer-service","ai:customer:context","");
   if(path.equals("/api/v1/accounts")||path.matches("/api/v1/accounts/[0-9a-fA-F-]{36}(/transactions)?"))return new Grant("account-service","ai:accounts:read","accounts:read");
   if(path.equals("/api/v1/loans")||path.equals("/api/v1/loans/products")||path.matches("/api/v1/loans/[0-9a-fA-F-]{36}"))return new Grant("loan-service","ai:loans:read","loans:apply");
   if(path.equals("/api/v1/deposits")||path.equals("/api/v1/deposits/products")||path.matches("/api/v1/deposits/[0-9a-fA-F-]{36}"))return new Grant("deposit-service","ai:deposits:read","deposits:open");
  }
  if(method.equals("POST")){
   if(path.equals("/api/v1/accounts/transfer-preview")||path.equals("/api/v1/accounts/transfer-preview/recipient"))return new Grant("account-service","ai:transfers:preview","transfers:create");
   if(path.equals("/api/v1/transfers"))return new Grant("transfer-service","ai:transfers:create","transfers:create");
   if(path.equals("/api/v1/loans/applications"))return new Grant("loan-service","ai:loans:apply","loans:apply");
   if(path.equals("/api/v1/deposits/applications"))return new Grant("deposit-service","ai:deposits:open","deposits:open");
  }
  return null;
 }
 private final JwtDecoder decoder;private final String serviceName;
 public AiDelegationFilter(JwtDecoder decoder,String serviceName){this.decoder=decoder;this.serviceName=serviceName;}
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws IOException,ServletException {
  var original=SecurityContextHolder.getContext().getAuthentication();
  if(!(original instanceof JwtAuthenticationToken service)||!KeycloakAuthorities.roles(service.getToken()).contains("SERVICE")||!"ai-orchestrator-service".equals(service.getToken().getClaimAsString("azp"))){chain.doFilter(req,res);return;}
  Grant grant=grant(req.getMethod(),req.getRequestURI());
  if(grant==null||!serviceName.equals(grant.target())||!AccessPolicy.internal(service.getToken(),grant.target(),grant.scope(),Set.of("ai-orchestrator-service"))){deny(req,res,403,"TOOL_SERVICE_DENIED");return;}
  String authorization=req.getHeader(HEADER);
  if(authorization==null||!authorization.startsWith("Bearer ")||authorization.length()>16384){deny(req,res,401,"DELEGATION_REQUIRED");return;}
  Jwt user;
  try{user=decoder.decode(authorization.substring(7));}catch(JwtException invalid){deny(req,res,401,"INVALID_DELEGATION");return;}
  if(!user.getAudience().contains("minibank-api")||!AccessPolicy.customer(user)||(!grant.permission().isEmpty()&&!AccessPolicy.permit(user,"CUSTOMER",grant.permission()))){deny(req,res,403,"CUSTOMER_PERMISSION_DENIED");return;}
  var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(new JwtAuthenticationToken(user,new KeycloakAuthorities().convert(user)));var previous=SecurityContextHolder.getContext();
  req.setAttribute("aiDelegatingClient","ai-orchestrator-service");
  try{SecurityContextHolder.setContext(context);chain.doFilter(req,res);}finally{SecurityContextHolder.setContext(previous);}
 }
 private void deny(HttpServletRequest req,HttpServletResponse res,int status,String code)throws IOException {
  String correlation=org.slf4j.MDC.get("correlationId");if(correlation==null)correlation=UUID.randomUUID().toString();
  res.setStatus(status);res.setContentType("application/json");res.setHeader(CorrelationFilter.HEADER,correlation);if(status==401)res.setHeader("WWW-Authenticate","Bearer");
  res.getWriter().write(new tools.jackson.databind.ObjectMapper().writeValueAsString(ApiError.of(status,code,"Banking tool authorization denied",req.getRequestURI(),correlation,Map.of())));
 }
}
