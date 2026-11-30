package com.minibank.ai.knowledge.documents;

import java.util.*;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.security.*;
import com.minibank.foundation.ApiProblem;

/** Clearances come exclusively from signed roles, never from query parameters. */
public record DocumentAccess(Set<String> classifications, Set<String> permissions) {
    public static DocumentAccess reader(Jwt jwt) {
        if(!AccessPolicy.knowledgeReader(jwt))throw new ApiProblem(403,"FORBIDDEN","Knowledge access denied");
        var classes=new HashSet<>(Set.of("PUBLIC"));
        var roles=KeycloakAuthorities.roles(jwt);
        if(roles.contains("CUSTOMER"))classes.add("CUSTOMER");
        if(roles.contains("BANK_OPERATOR"))classes.add("STAFF");
        if(roles.contains("ADMIN"))classes.addAll(Set.of("CUSTOMER","STAFF","RESTRICTED"));
        var permissions=new HashSet<>(KeycloakAuthorities.permissions(jwt));
        permissions.retainAll(KeycloakAuthorities.scopes(jwt));
        return new DocumentAccess(Set.copyOf(classes),Set.copyOf(permissions));
    }
    public static void admin(Jwt jwt) {
        if(!AccessPolicy.permit(jwt,"ADMIN","knowledge:manage"))throw new ApiProblem(403,"FORBIDDEN","Document administration denied");
    }
}
