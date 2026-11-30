#!/bin/sh
set -eu
for service in customer account card transfer loan deposit keycloak ai_orchestrator ai_knowledge; do
  prefix=$(printf '%s' "$service" | tr '[:lower:]' '[:upper:]')
  role=$(printenv "${prefix}_DB_USER")
  password=$(printenv "${prefix}_DB_PASSWORD")
  psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set=ON_ERROR_STOP=1 --set=role="$role" --set=password="$password" --set=schema="$service" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT', :'role', :'password') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname=:'role') \gexec
SELECT format('CREATE SCHEMA IF NOT EXISTS %I AUTHORIZATION %I', :'schema', :'role') \gexec
SELECT format('ALTER ROLE %I IN DATABASE minibank SET search_path TO %I', :'role', :'schema') \gexec
SQL
done
psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set=ON_ERROR_STOP=1 <<'SQL'
REVOKE ALL ON SCHEMA public FROM PUBLIC;
REVOKE CREATE ON DATABASE minibank FROM PUBLIC;
SQL

# Only the bootstrap administrator installs extensions. Application roles stay restricted.
psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set=ON_ERROR_STOP=1 --set=knowledge_role="$AI_KNOWLEDGE_DB_USER" <<'SQL'
CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;
SELECT format('GRANT USAGE ON SCHEMA public TO %I', :'knowledge_role') \gexec
SQL
