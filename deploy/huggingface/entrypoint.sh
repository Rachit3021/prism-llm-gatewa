#!/usr/bin/env bash
# Starts PostgreSQL (localhost only), both mock providers, then the gateway in the foreground.
# If the gateway exits, the container exits and the platform restarts it.
set -euo pipefail

# The base image sets PGDATA to a root-owned path; always use a directory this user owns.
PGDATA="$HOME/pgdata"
export PGDATA
PGPORT=5432
export PGHOST=127.0.0.1 PGPORT PGUSER=prism_user

if [ ! -s "$PGDATA/PG_VERSION" ]; then
  echo "[prism] initialising PostgreSQL in $PGDATA"
  # Superuser prism_user (needed for CREATE EXTENSION vector); trust auth is safe because the
  # database only listens on 127.0.0.1 inside this container.
  initdb -D "$PGDATA" --username=prism_user --auth=trust --encoding=UTF8 >/dev/null
fi
pg_ctl -D "$PGDATA" -l "$HOME/postgres.log" -w \
  -o "-c listen_addresses=127.0.0.1 -p $PGPORT -k /tmp -c shared_buffers=64MB -c max_connections=40" start
psql -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = 'prism'" | grep -q 1 || createdb prism
echo "[prism] PostgreSQL ready"

python3 -u /app/scripts/mock_provider.py --port 9001 --name alpha > "$HOME/alpha.log" 2>&1 &
python3 -u /app/scripts/mock_provider.py --port 9002 --name beta  > "$HOME/beta.log"  2>&1 &
echo "[prism] mock providers alpha (:9001) and beta (:9002) started"

export DB_URL="jdbc:postgresql://127.0.0.1:${PGPORT}/prism" DB_USER=prism_user DB_PASSWORD=unused
export PRISM_ALPHA_URL=http://127.0.0.1:9001/v1 PRISM_BETA_URL=http://127.0.0.1:9002/v1
export DB_POOL_SIZE="${DB_POOL_SIZE:-15}"
export JAVA_TOOL_OPTIONS="${PRISM_JAVA_OPTS:--XX:MaxRAMPercentage=50}"
if [ "${PRISM_ADMIN_TOKEN:-prism-admin-dev}" = "prism-admin-dev" ]; then
  echo "[prism] WARNING: using the default admin token. Set a PRISM_ADMIN_TOKEN secret for a public Space."
fi

echo "[prism] starting gateway on port ${PORT:-7860}"
exec java -jar /app/app.jar
