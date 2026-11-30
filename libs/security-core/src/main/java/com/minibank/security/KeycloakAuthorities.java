package com.minibank.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/** Only known realm roles and this API's client permissions become authorities. */
public final class KeycloakAuthorities implements Converter<Jwt, Collection<GrantedAuthority>> {
    public static final Set<String> ROLES = Set.of("CUSTOMER", "BANK_OPERATOR", "ADMIN", "SERVICE");
    public static final Set<String> PERMISSIONS = Set.of("customers:read", "customers:manage", "accounts:read", "accounts:open", "transfers:create", "cards:order", "cards:approve",
            "loans:apply", "loans:approve", "deposits:open", "applications:review", "products:manage", "users:manage", "knowledge:read", "knowledge:manage");
    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        var result = new LinkedHashSet<GrantedAuthority>();
        result.addAll(new JwtGrantedAuthoritiesConverter().convert(jwt));
        roles(jwt).forEach(role -> result.add(new SimpleGrantedAuthority("ROLE_" + role)));
        permissions(jwt).forEach(permission -> result.add(new SimpleGrantedAuthority("PERM_" + permission)));
        return result;
    }
    public static Set<String> roles(Jwt jwt) {
        return knownRoles(jwt.getClaim("realm_access"), ROLES);
    }
    public static Set<String> permissions(Jwt jwt) {
        Object access = jwt.getClaim("resource_access");
        return access instanceof Map<?, ?> clients ? knownRoles(clients.get("minibank-api"), PERMISSIONS) : Set.of();
    }
    private static Set<String> knownRoles(Object value, Set<String> allowed) {
        var result = new LinkedHashSet<String>();
        if (value instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?> roles) {
            for (Object role : roles) if (role instanceof String name && allowed.contains(name)) result.add(name);
        }
        return result;
    }
    public static Set<String> scopes(Jwt jwt) {
        Object value = jwt.getClaim("scope");
        return value instanceof String scopes && !scopes.isBlank() ? Set.copyOf(java.util.Arrays.asList(scopes.trim().split("\\s+"))) : Set.of();
    }
}
