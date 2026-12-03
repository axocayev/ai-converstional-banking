package com.minibank.security;

import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;

/** One deny-by-default policy used at the gateway and directly at every service. */
public final class AccessPolicy {
    public static boolean customer(Jwt jwt) {
        return KeycloakAuthorities.roles(jwt).contains("CUSTOMER") && !KeycloakAuthorities.roles(jwt).contains("SERVICE");
    }
    public static boolean permit(Jwt jwt, String role, String permission) {
        return !KeycloakAuthorities.roles(jwt).contains("SERVICE")
                && KeycloakAuthorities.roles(jwt).contains(role)
                && KeycloakAuthorities.permissions(jwt).contains(permission)
                && KeycloakAuthorities.scopes(jwt).contains(permission);
    }
    public static boolean internal(Jwt jwt, String audience, String scope, Set<String> callers) {
        return KeycloakAuthorities.roles(jwt).contains("SERVICE") && jwt.getAudience().contains(audience)
                && KeycloakAuthorities.scopes(jwt).contains(scope) && callers.contains(jwt.getClaimAsString("azp"));
    }
    public static boolean loanDecision(Jwt jwt) { return permit(jwt,"BANK_OPERATOR","loans:approve") || permit(jwt,"ADMIN","loans:approve"); }
    public static boolean loanReviewer(Jwt jwt) { return loanDecision(jwt) || permit(jwt,"BANK_OPERATOR","applications:review") || permit(jwt,"ADMIN","applications:review"); }
    public static boolean allow(Jwt jwt, String method, String path, boolean internalAllowed) {
        boolean get = method.equals("GET");
        if(path.matches("/api/v1/ai/messages/[0-9a-fA-F-]{36}/feedback"))return method.equals("PUT")&&permit(jwt,"CUSTOMER","knowledge:read");
        if(path.equals("/api/v1/ai/feedback/summary"))return get&&permit(jwt,"ADMIN","knowledge:manage");
        if (path.equals("/api/v1/knowledge/query")) return method.equals("POST") && knowledgeReader(jwt);
        if (path.equals("/api/v1/knowledge/documents")) return (get || method.equals("POST")) && permit(jwt,"ADMIN","knowledge:manage");
        if (path.matches("/api/v1/knowledge/documents/[0-9a-fA-F-]{36}(/(versions|reindex))?"))
            return (get && !path.endsWith("/reindex") || method.equals("DELETE") && !path.endsWith("/versions") && !path.endsWith("/reindex") || method.equals("POST") && (path.endsWith("/versions") || path.endsWith("/reindex"))) && permit(jwt,"ADMIN","knowledge:manage");
        if ((path.equals("/api/v1/ai/sessions") || path.matches("/api/v1/ai/sessions/[0-9a-fA-F-]{36}/messages")) && get) return customer(jwt);
        if (path.equals("/api/v1/ai/memory")) return (get || method.equals("DELETE")) && customer(jwt);
        if (path.equals("/api/v1/ai/memory/options")) return method.equals("PUT") && customer(jwt);
        if (path.matches("/api/v1/ai/memory/facts/[0-9a-fA-F-]{36}")) return method.equals("DELETE") && customer(jwt);
        if(path.equals("/api/v1/ai/health") || path.equals("/api/v1/ai/chat")) return (get && path.endsWith("/health") || method.equals("POST") && path.endsWith("/chat")) && (customer(jwt) || permit(jwt,"BANK_OPERATOR","applications:review") || permit(jwt,"ADMIN","products:manage"));
        boolean post = method.equals("POST");
        if (internalAllowed && path.equals("/internal/v1/customer-identities/resolve")) {
            return get && internal(jwt, "customer-service", "internal:customers:resolve",
                    Set.of("account-service", "card-service", "transfer-service", "loan-service", "deposit-service"));
        }
        if (internalAllowed && (path.equals("/internal/v1/account-operations/transfers") || path.equals("/internal/v1/account-operations/transfers/expire")))
            return post && internal(jwt,"account-service","internal:accounts:transfers:post",Set.of("transfer-service"));
        if (internalAllowed && path.equals("/internal/v1/account-operations/loan-disbursements"))
            return post && internal(jwt,"account-service","internal:accounts:loans:disburse",Set.of("loan-service"));
        if (internalAllowed && path.equals("/internal/v1/account-operations/deposit-fundings"))
            return post && internal(jwt,"account-service","internal:accounts:deposits:fund",Set.of("deposit-service"));
        if (internalAllowed && path.matches("/internal/v1/account-operations/deposit-fundings/[^/]+/outcome"))
            return get && internal(jwt,"account-service","internal:accounts:operations:read",Set.of("deposit-service"));
        if (internalAllowed && path.matches("/internal/v1/accounts/[^/]+/deposit-eligibility"))
            return get && internal(jwt,"account-service","internal:accounts:deposits:validate",Set.of("deposit-service"));
        if (internalAllowed && path.matches("/internal/v1/accounts/[^/]+/loan-eligibility"))
            return get && internal(jwt,"account-service","internal:accounts:loans:validate",Set.of("loan-service"));
        if (internalAllowed && path.matches("/internal/v1/account-operations/loan-disbursements/[^/]+/outcome"))
            return get && internal(jwt,"account-service","internal:accounts:operations:read",Set.of("loan-service"));
        if (path.equals("/api/v1/customers/search")) return get && (permit(jwt,"BANK_OPERATOR","customers:read") || permit(jwt,"ADMIN","customers:read"));
        if (path.equals("/api/v1/accounts/staff")) return get && (permit(jwt,"BANK_OPERATOR","customers:read") || permit(jwt,"ADMIN","customers:read"));
        if (path.equals("/api/v1/transfers/staff")) return get && (permit(jwt,"BANK_OPERATOR","applications:review") || permit(jwt,"ADMIN","applications:review"));
        if (path.equals("/api/v1/deposits/staff")) return get && (permit(jwt,"BANK_OPERATOR","applications:review") || permit(jwt,"ADMIN","applications:review"));
        if (path.matches("/api/v1/(cards|loans|deposits)/products/manage")) return (get || post) && permit(jwt,"ADMIN","products:manage");
        if (path.matches("/api/v1/(cards|loans|deposits)/products/manage/[^/]+")) return method.equals("PUT") && permit(jwt,"ADMIN","products:manage");
        if (path.matches("/api/v1/(cards|loans|deposits)/products/manage/[^/]+/deactivate")) return method.equals("PATCH") && permit(jwt,"ADMIN","products:manage");
        if (path.equals("/api/v1/loans/products")) return get && permit(jwt,"CUSTOMER","loans:apply");
        if (path.equals("/api/v1/loans/applications/review")) return get && loanReviewer(jwt);
        if (path.matches("/api/v1/loans/applications/[^/]+/review")) return get && loanReviewer(jwt);
        if (path.matches("/api/v1/loans/applications/[^/]+/audit")) return get && (loanReviewer(jwt) || permit(jwt,"CUSTOMER","loans:apply"));
        if (path.matches("/api/v1/loans/applications/[^/]+/(approve|reject)")) return post && loanDecision(jwt);
        if (path.equals("/api/v1/loans/applications")) return (get || post) && permit(jwt,"CUSTOMER","loans:apply");
        if (path.matches("/api/v1/loans/applications/[^/]+")) return get && permit(jwt,"CUSTOMER","loans:apply");
        if (path.equals("/api/v1/loans/review") || path.matches("/api/v1/loans/[^/]+/approve") || (post && path.equals("/api/v1/loans"))) return false;
        if (internalAllowed && path.matches("/internal/v1/account-operations/transfers/[^/]+/outcome"))
            return get && internal(jwt,"account-service","internal:accounts:operations:read",Set.of("transfer-service"));
        if (internalAllowed && path.matches("/internal/v1/account-operations/[^/]+"))
            return get && internal(jwt,"account-service","internal:accounts:operations:read",Set.of("transfer-service","loan-service","deposit-service"));
        if (path.matches("/api/v1/ai/transfers/[0-9a-fA-F-]{36}(/(confirm|cancel))?"))
            return (get && !path.endsWith("/confirm") && !path.endsWith("/cancel") || post && (path.endsWith("/confirm") || path.endsWith("/cancel"))) && permit(jwt,"CUSTOMER","transfers:create");
        if (path.matches("/api/v1/ai/sessions/[0-9a-fA-F-]{36}/transfers")) return get && permit(jwt,"CUSTOMER","transfers:create");
        if (path.matches("/api/v1/transfers/operations/[0-9a-fA-F-]{36}")) return get && permit(jwt,"CUSTOMER","transfers:create");
        if (path.equals("/api/v1/accounts/transfer-preview/recipient")) return post && permit(jwt,"CUSTOMER","transfers:create");
        if (path.equals("/api/v1/accounts/transfer-preview")) return post && permit(jwt,"CUSTOMER","transfers:create");
        if (path.matches("/api/v1/accounts/[^/]+/transactions")) return get && permit(jwt,"CUSTOMER","accounts:read");
        if (internalAllowed && path.matches("/internal/v1/accounts/[^/]+/card-eligibility"))
            return get && internal(jwt,"account-service","internal:accounts:cards:validate",Set.of("card-service"));
        if (path.equals("/api/v1/cards/orders/review")) return get && (permit(jwt,"BANK_OPERATOR","applications:review") || permit(jwt,"ADMIN","applications:review"));
        if (path.matches("/api/v1/cards/orders/[^/]+/(approve|reject)"))
            return post && ((permit(jwt,"BANK_OPERATOR","applications:review") && permit(jwt,"BANK_OPERATOR","cards:approve")) || (permit(jwt,"ADMIN","applications:review") && permit(jwt,"ADMIN","cards:approve")));
        if (path.equals("/api/v1/cards/products")) return get && permit(jwt,"CUSTOMER","cards:order");
        if (path.equals("/api/v1/cards/orders")) return (get || post) && permit(jwt,"CUSTOMER","cards:order");
        if (path.matches("/api/v1/cards/orders/[^/]+")) return get && permit(jwt,"CUSTOMER","cards:order");
        if (path.matches("/api/v1/cards/[^/]+/activate")) return post && permit(jwt,"CUSTOMER","cards:order");
        if (internalAllowed && path.matches("/internal/v1/accounts/[^/]+/ownership")) {
            return get && internal(jwt, "account-service", "internal:accounts:ownership", Set.of("card-service", "transfer-service"));
        }
        if (internalAllowed && path.matches("/internal/v1/customers/[^/]+/eligibility")) {
            return get && internal(jwt, "customer-service", "internal:customers:eligibility",
                    Set.of("account-service", "card-service", "transfer-service", "loan-service", "deposit-service"));
        }
        if (path.equals("/api/v1/customers/me")) return customer(jwt) && (get || method.equals("PATCH"));
        if (path.matches("/api/v1/customers/[^/]+/status")) {
            return method.equals("PATCH") && ((permit(jwt, "BANK_OPERATOR", "customers:read") && permit(jwt, "BANK_OPERATOR", "customers:manage")) || (permit(jwt,"ADMIN","customers:read") && permit(jwt,"ADMIN","customers:manage")));
        }
        if (path.matches("/api/v1/customers/[^/]+")) return get && (permit(jwt, "BANK_OPERATOR", "customers:read") || permit(jwt,"ADMIN","customers:read"));
        if (path.equals("/api/v1/me")) {
            var roles = KeycloakAuthorities.roles(jwt);
            return get && !roles.contains("SERVICE") && (roles.contains("CUSTOMER") || roles.contains("BANK_OPERATOR") || roles.contains("ADMIN"));
        }
        if (path.equals("/api/v1/deposits/products")) return get && permit(jwt,"CUSTOMER","deposits:open");
        if (path.equals("/api/v1/deposits/applications")) return (get || post) && permit(jwt,"CUSTOMER","deposits:open");
        if (path.matches("/api/v1/deposits/applications/[^/]+")) return get && permit(jwt,"CUSTOMER","deposits:open");
        if (path.equals("/api/v1/deposits/review") || (post && path.equals("/api/v1/deposits"))) return false;
        if (path.equals("/api/v1/products") || path.startsWith("/api/v1/products/")) return permit(jwt, "ADMIN", "products:manage");
        if (path.equals("/api/v1/users/lookup")) return get && permit(jwt,"ADMIN","users:manage");
        if (path.matches("/api/v1/users/[^/]+/(roles|scope)")) return (get || method.equals("PUT")) && permit(jwt,"ADMIN","users:manage");
        if (post && path.equals("/api/v1/cards")) return false;
        if (!customer(jwt)) return false;
        if (post && path.equals("/api/v1/accounts")) return permit(jwt, "CUSTOMER", "accounts:open");
        if (path.equals("/api/v1/customers")) return get || post;
        String[][] resources = {{"accounts", "accounts:read"}, {"cards", "cards:order"}, {"transfers", "transfers:create"},
                {"loans", "loans:apply"}, {"deposits", "deposits:open"}};
        for (var resource : resources) {
            String collection = "/api/v1/" + resource[0];
            if (path.equals(collection) || path.matches(collection + "/[^/]+")) {
                return (get || (post && path.equals(collection))) && permit(jwt, "CUSTOMER", resource[1]);
            }
        }
        return false;
    }
    public static boolean knowledgeReader(Jwt jwt) {
        return permit(jwt,"CUSTOMER","knowledge:read") || permit(jwt,"BANK_OPERATOR","knowledge:read") || permit(jwt,"ADMIN","knowledge:read");
    }
    private AccessPolicy() {}
}
