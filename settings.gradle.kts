rootProject.name = "minibank"

include(
    "libs:ai-common",
    "libs:ai-banking-tools",
    "services:ai-orchestrator-service",
    "services:ai-knowledge-service",
    "libs:security-core",
    "libs:service-foundation",
    "apps:api-gateway",
    "services:customer-service",
    "services:account-service",
    "services:card-service",
    "services:transfer-service",
    "services:loan-service",
    "services:deposit-service",
)
