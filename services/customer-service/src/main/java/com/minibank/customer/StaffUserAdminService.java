package com.minibank.customer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
@PreAuthorize("hasRole('ADMIN') and hasAuthority('PERM_users:manage') and hasAuthority('SCOPE_users:manage')")
public class StaffUserAdminService {
 private static final Set<String> ALLOWED=Set.of("CUSTOMER","BANK_OPERATOR","ADMIN");
 private final RestClient http;private final JdbcTemplate audit;private final CustomerRepository customers;private final String secret;
 public StaffUserAdminService(@Value("${KEYCLOAK_INTERNAL_URL:http://localhost:8180}") String base,
  @Value("${KEYCLOAK_ADMIN_SERVICE_SECRET:}") String secret,JdbcTemplate audit,CustomerRepository customers){
  this.http=RestClient.builder().baseUrl(base).build();this.secret=secret;this.audit=audit;this.customers=customers;
 }
 private String token(){
  if(secret.isBlank())throw CustomerProblem.adminUnavailable();
  try {
   @SuppressWarnings("unchecked") var body=http.post().uri("/realms/minibank/protocol/openid-connect/token")
    .headers(h->h.setBasicAuth("minibank-admin-service",secret,StandardCharsets.UTF_8))
    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body("grant_type=client_credentials")
    .retrieve().body(Map.class);
   return String.valueOf(body.get("access_token"));
  } catch(RestClientResponseException ex){throw CustomerProblem.adminUnavailable();}
 }
 private String path(UUID subject){return "/admin/realms/minibank/users/"+subject;}
 @SuppressWarnings("unchecked") private Map<String,Object> user(UUID subject,String token){
  try {return http.get().uri(path(subject)).headers(h->h.setBearerAuth(token)).retrieve().body(Map.class);}
  catch(RestClientResponseException ex){if(ex.getStatusCode().value()==404)throw CustomerProblem.missing();throw CustomerProblem.adminUnavailable();}
 }
 @SuppressWarnings("unchecked") private List<Map<String,Object>> mapped(UUID subject,String token){
  try{return http.get().uri(path(subject)+"/role-mappings/realm").headers(h->h.setBearerAuth(token)).retrieve().body(List.class);}
  catch(RestClientResponseException ex){throw CustomerProblem.adminUnavailable();}
 }
 @SuppressWarnings("unchecked") public StaffUserAdminController.UserLookup lookup(String username){
  if(username==null||!username.matches("[A-Za-z0-9._-]{3,80}"))throw CustomerProblem.invalidSearch();
  String token=token();
  try {var users=(List<Map<String,Object>>)http.get().uri("/admin/realms/minibank/users?username="+java.net.URLEncoder.encode(username,StandardCharsets.UTF_8)+"&exact=true&max=1").headers(h->h.setBearerAuth(token)).retrieve().body(List.class);
   if(users.isEmpty())throw CustomerProblem.missing();var row=users.getFirst();UUID subject=UUID.fromString((String)row.get("id"));return new StaffUserAdminController.UserLookup(subject.toString(),(String)row.get("username"),names(mapped(subject,token)));
  }catch(RestClientResponseException ex){throw CustomerProblem.adminUnavailable();}
 }
 public StaffUserAdminController.UserRoles roles(UUID subject){String token=token();user(subject,token);return new StaffUserAdminController.UserRoles(subject.toString(),names(mapped(subject,token)));}
 public StaffUserAdminController.UserRoles setRoles(UUID subject,Set<String> requested,Jwt actor){
  if(subject.toString().equals(actor.getSubject())||requested.contains("SERVICE")||!ALLOWED.containsAll(requested)||requested.isEmpty())throw CustomerProblem.invalidRoles();
  String token=token();user(subject,token);var existing=mapped(subject,token);var current=names(existing);
  if(existing.stream().anyMatch(r->"SERVICE".equals(r.get("name"))))throw CustomerProblem.invalidRoles();
  var remove=existing.stream().filter(r->ALLOWED.contains(r.get("name"))&&!requested.contains(r.get("name"))).toList();
  try {
   var add=new ArrayList<Map<String,Object>>();
   for(String role:requested)if(!current.contains(role))add.add(http.get().uri("/admin/realms/minibank/roles/"+role).headers(h->h.setBearerAuth(token)).retrieve().body(Map.class));
   if(!add.isEmpty())http.post().uri(path(subject)+"/role-mappings/realm").headers(h->h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON).body(add).retrieve().toBodilessEntity();
   if(!remove.isEmpty())http.method(org.springframework.http.HttpMethod.DELETE).uri(path(subject)+"/role-mappings/realm").headers(h->h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON).body(remove).retrieve().toBodilessEntity();
  } catch(RestClientResponseException ex){throw CustomerProblem.adminUnavailable();}
  audit(subject,actor,"ROLES_UPDATED");return roles(subject);
 }
 public StaffUserAdminController.UserScope scope(UUID subject){String token=token();return new StaffUserAdminController.UserScope(subject.toString(),scopeValues(user(subject,token)));}
 @SuppressWarnings("unchecked") public StaffUserAdminController.UserScope setScope(UUID subject,Set<UUID> ids,Jwt actor){
  if(subject.toString().equals(actor.getSubject())||ids.size()>100||ids.stream().anyMatch(id->!customers.existsById(id)))throw CustomerProblem.invalidScope();
  String token=token();var representation=user(subject,token);
  var roles=names(mapped(subject,token));if(!roles.contains("BANK_OPERATOR")||mapped(subject,token).stream().anyMatch(r->"SERVICE".equals(r.get("name"))))throw CustomerProblem.invalidScope();
  Map<String,Object> attributes=representation.get("attributes") instanceof Map<?,?> source?new HashMap<>((Map<String,Object>)source):new HashMap<>();
  attributes.put("assigned_customer_ids",ids.stream().map(UUID::toString).sorted().toList());representation.put("attributes",attributes);
  try {http.put().uri(path(subject)).headers(h->h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON).body(representation).retrieve().toBodilessEntity();}
  catch(RestClientResponseException ex){throw CustomerProblem.adminUnavailable();}
  audit(subject,actor,"SCOPE_UPDATED");return scope(subject);
 }
 private Set<String> names(List<Map<String,Object>> rows){Set<String> values=new LinkedHashSet<>();for(var row:rows)if(ALLOWED.contains(row.get("name")))values.add((String)row.get("name"));return Set.copyOf(values);}
 private Set<UUID> scopeValues(Map<String,Object> user){Object attrs=user.get("attributes");if(!(attrs instanceof Map<?,?> map)||!(map.get("assigned_customer_ids") instanceof Collection<?> values))return Set.of();Set<UUID> result=new LinkedHashSet<>();for(var value:values)try{result.add(UUID.fromString(value.toString()));}catch(IllegalArgumentException ignored){}return Set.copyOf(result);}
 private void audit(UUID target,Jwt actor,String action){audit.update("insert into staff_user_audit(id,target_subject,actor_subject,action,occurred_at) values(?,?,?,?,CURRENT_TIMESTAMP)",UUID.randomUUID(),target.toString(),actor.getSubject(),action);}
}
