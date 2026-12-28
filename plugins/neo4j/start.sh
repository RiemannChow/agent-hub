#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
# Keep the standalone project's existing neo4j_* volumes.
exec docker compose -f ../../docker-compose.yml -p "${COMPOSE_PROJECT_NAME:-neo4j}" up -d neo4j
