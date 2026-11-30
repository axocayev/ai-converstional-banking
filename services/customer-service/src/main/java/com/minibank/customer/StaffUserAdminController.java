package com.minibank.customer;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/users")
public class StaffUserAdminController {
 private final StaffUserAdminService service;
 public StaffUserAdminController(StaffUserAdminService service){this.service=service;}
 public record Roles(@NotNull @Size(max=3) Set<String> roles) {}
 public record Scope(@NotNull @Size(max=100) Set<UUID> customerIds) {}
 public record UserRoles(String subject,Set<String> roles) {}
 public record UserScope(String subject,Set<UUID> customerIds) {}
 public record UserLookup(String subject,String username,Set<String> roles) {}
 @GetMapping("/lookup") public UserLookup lookup(@RequestParam String username){return service.lookup(username);}
 @GetMapping("/{subject}/roles") public UserRoles roles(@PathVariable UUID subject){return service.roles(subject);}
 @PutMapping("/{subject}/roles") public UserRoles roles(@PathVariable UUID subject,@Valid @RequestBody Roles roles,@AuthenticationPrincipal Jwt jwt){return service.setRoles(subject,roles.roles(),jwt);}
 @GetMapping("/{subject}/scope") public UserScope scope(@PathVariable UUID subject){return service.scope(subject);}
 @PutMapping("/{subject}/scope") public UserScope scope(@PathVariable UUID subject,@Valid @RequestBody Scope scope,@AuthenticationPrincipal Jwt jwt){return service.setScope(subject,scope.customerIds(),jwt);}
}
