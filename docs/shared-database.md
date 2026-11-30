# Shared PostgreSQL deployment

Compose uses one PostgreSQL 17 instance and database `minibank`. Schemas `customer`, `account`, `card`, `transfer`, `loan`, `deposit`, and `keycloak` have separate login roles and passwords. Applications select their schema through JDBC `currentSchema`; the role also has a database-specific search path. Liquibase tracking tables therefore belong to each service schema. Keycloak explicitly selects its own schema. No service receives bootstrap administrator credentials or grants on another service's schema.

Fresh setup: run `python3 scripts/init-env.py --upgrade`, then `docker compose up --build -d --wait`. A dedicated `postgres-init` container creates missing roles and schemas before application startup; reruns preserve existing data and credentials. Do not delete existing legacy volumes to upgrade.

For an existing deployment, review and run `python3 scripts/migrate-shared-database.py --confirm-maintenance`. It requires the original `minibank-*-db-1` containers and credentials, stops application traffic, makes private custom-format backups under ignored `backups/`, verifies empty destination schemas, restores and renames each namespace, and leaves legacy databases and volumes intact. Rebuild/start the new deployment afterward. Do not use `--remove-orphans` before migration. Schema migration and deployment must be verified before retiring old containers.

If migration fails, keep application traffic stopped. Preserve both backups and legacy volumes. Inspect the failure before retrying: a partially populated destination deliberately fails the empty-schema guard. Do not clear schemas containing data you need. Backups contain identity and financial demo data and must remain private.

The migration has not been executed in the current agent environment because Docker socket access is denied. Compose syntax and script syntax can be checked locally; successful data transfer and schema isolation require the running PostgreSQL deployment.
