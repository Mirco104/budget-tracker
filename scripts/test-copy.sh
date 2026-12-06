#!/usr/bin/env bash
# Copies the accounts in TEST_COPY_ACCOUNTS from production into the test environment (#227, decision 114,
# docs/betrieb.md "Testumgebung") and replaces all data of the test environment. Runs only in the test clone.
# Production is only read (pg_dump). The other accounts are removed in a throwaway database without network, so their
# data never reaches the test environment. Passwords stay; passkeys, devices, invitations and reset links do not come.
# Usage: scripts/test-copy.sh
set -euo pipefail

main() {
  cd "$(dirname "$0")/.."
  # shellcheck source=test-env/common.sh
  . scripts/test-env/common.sh

  local accounts admin wanted copied work filter
  accounts=$(env_value TEST_COPY_ACCOUNTS | tr -d ' ' | tr '[:upper:]' '[:lower:]')
  [ -n "${accounts//,/}" ] || fail "TEST_COPY_ACCOUNTS in .env ist leer. Ohne Auswahl wird nichts kopiert."

  admin=$(env_value ADMIN_EMAIL | tr -d ' ' | tr '[:upper:]' '[:lower:]')
  if [ -n "$admin" ] && [[ ",$accounts," != *",$admin,"* ]] && [ -z "$(env_value ADMIN_PASSWORD)" ]; then
    echo "Warnung: ADMIN_EMAIL steht nicht in TEST_COPY_ACCOUNTS und ADMIN_PASSWORD ist leer;" \
      "die Testumgebung hat dann keinen Systemadmin." >&2
  fi

  work=$(mktemp -d)
  filter="budget-tracker-test-filter-$$"
  # shellcheck disable=SC2064 # expand now: the variables are local
  trap "docker rm -f -v '$filter' >/dev/null 2>&1 || true; rm -rf '$work'" EXIT

  echo "Lese die Produktion in $prod_dir (nur pg_dump) ..."
  (cd "$prod_dir" && docker compose exec -T db pg_dump -U budget -d budget -Fc) > "$work/production.dump"

  echo "Filtere die Konten in einer Wegwerf-Datenbank ohne Netzwerk ..."
  docker run -d --rm --name "$filter" --network none \
    -e POSTGRES_DB=budget -e POSTGRES_USER=budget -e POSTGRES_PASSWORD=throwaway \
    postgres:17.12-alpine >/dev/null
  # Over TCP: during its first start the image runs a temporary server on the socket only
  local tries=0
  until docker exec "$filter" pg_isready -q -h 127.0.0.1 -U budget -d budget; do
    tries=$((tries + 1))
    [ "$tries" -lt 60 ] || fail "Die Wegwerf-Datenbank startet nicht."
    sleep 1
  done
  docker exec -i "$filter" pg_restore -U budget -d budget --no-owner --exit-on-error < "$work/production.dump"
  rm -f "$work/production.dump"
  copied=$(docker exec -i "$filter" psql -U budget -d budget -q -X -v ON_ERROR_STOP=1 -v accounts="$accounts" \
    < scripts/test-env/filter-accounts.sql | tr -d '\r')
  [ -n "$copied" ] || fail "Keines der Konten aus TEST_COPY_ACCOUNTS gibt es in der Produktion."
  docker exec "$filter" pg_dump -U budget -d budget -Fc > "$work/filtered.dump"
  docker rm -f -v "$filter" >/dev/null

  echo "Ersetze die Daten der Testumgebung ..."
  docker compose stop app
  docker compose up -d --wait db
  docker compose exec -T db psql -U budget -d budget -q -X -v ON_ERROR_STOP=1 \
    -c 'set client_min_messages = warning' -c 'drop schema public cascade' -c 'create schema public'
  docker compose exec -T db pg_restore -U budget -d budget --no-owner --exit-on-error < "$work/filtered.dump"
  docker compose up -d app

  echo "Kopiert:"
  echo "$copied" | sed 's/^/  /'
  for wanted in ${accounts//,/ }; do
    grep -qxF "$wanted" <<< "$copied" || echo "Warnung: $wanted gibt es in der Produktion nicht." >&2
  done
  echo "Fertig. Die Testumgebung startet neu; Passkeys gelten hier nicht und werden bei Bedarf neu angelegt."
}

main "$@"
exit
