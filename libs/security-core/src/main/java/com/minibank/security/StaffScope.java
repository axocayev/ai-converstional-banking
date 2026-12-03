package com.minibank.security;

import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

/** Customer IDs in this signed token define the operator's assignment. Empty means no access. */
public final class StaffScope {
    private StaffScope() {}
    public static Set<UUID> assigned(Jwt jwt) {
        if (!AccessPolicy.permit(jwt,"BANK_OPERATOR","customers:read")) return Set.of();
        Object claim=jwt.getClaim("assigned_customer_ids");
        if (!(claim instanceof Collection<?> values)) return Set.of();
        Set<UUID> ids=new LinkedHashSet<>();
        for (Object value:values) {
            if (!(value instanceof String text)) return Set.of();
            try { ids.add(UUID.fromString(text)); } catch (IllegalArgumentException invalid) { return Set.of(); }
            if (ids.size()>100) return Set.of();
        }
        return Set.copyOf(ids);
    }
    public static boolean allowed(Jwt jwt,UUID customer) {
        return AccessPolicy.permit(jwt,"ADMIN","customers:read") || (customer!=null && assigned(jwt).contains(customer));
    }
    public static void require(Jwt jwt,UUID customer) {
        if (!allowed(jwt,customer)) throw new AccessDeniedException("Customer outside assigned scope");
    }
}
