# Shared checks of scripts/test-update.sh and scripts/test-copy.sh (#227, docs/betrieb.md "Testumgebung").
# Sourced from the root of the test clone. Stops unless this folder is clearly the test environment, so no test script
# can change production.

# Values from the shell would win over .env and could point docker compose at another project
unset COMPOSE_PROJECT_NAME COMPOSE_FILE COMPOSE_PROFILES

fail() {
  echo "Abbruch: $*" >&2
  exit 1
}

# Value of KEY in the .env of folder $2 (default: this one), without quotes and carriage return
env_value() {
  local file="${2:-.}/.env"
  sed -n "s/^$1=//p" "$file" | tail -n 1 | tr -d '\r' | sed -e 's/^"\(.*\)"$/\1/' -e "s/^'\(.*\)'$/\1/"
}

# Project name docker compose uses for folder $1: COMPOSE_PROJECT_NAME from its .env, otherwise the folder name
compose_project() {
  local name
  name=$(env_value COMPOSE_PROJECT_NAME "$1")
  [ -n "$name" ] || name=$(basename "$(cd "$1" && pwd -P)")
  echo "$name" | tr '[:upper:]' '[:lower:]' | tr -cd 'a-z0-9_-'
}

[ -f .env ] || fail "Keine .env in $(pwd). Vorlage: .env.test.example"
[ "$(env_value APP_MODE)" = test ] || fail "In .env fehlt APP_MODE=test. Diese Skripte laufen nur in der Testumgebung."
test_project=$(env_value COMPOSE_PROJECT_NAME)
[ -n "$test_project" ] || fail "In .env fehlt COMPOSE_PROJECT_NAME (z. B. budget-tracker-test)."
# Real data over plain HTTP: only reachable on this server (SSH tunnel); Docker ports bypass the firewall
case "$(env_value APP_BIND)" in
  "" | 127.0.0.1 | localhost) ;;
  *) fail "APP_BIND=$(env_value APP_BIND) in .env. Die Testumgebung lauscht nur auf 127.0.0.1 (Zugang per SSH-Tunnel)." ;;
esac

# Production: another folder with another compose project, and not a test environment itself
prod_dir=$(env_value PROD_DIR)
[ -n "$prod_dir" ] || fail "In .env fehlt PROD_DIR (Ordner der Produktion, z. B. /opt/budget-tracker)."
[ -f "$prod_dir/.env" ] || fail "In PROD_DIR=$prod_dir liegt keine .env."
[ "$(cd "$prod_dir" && pwd -P)" != "$(pwd -P)" ] || fail "PROD_DIR zeigt auf die Testumgebung selbst."
[ "$(compose_project "$prod_dir")" != "$(compose_project .)" ] \
  || fail "Produktion und Testumgebung haben denselben Projektnamen ($test_project)."
[ "$(env_value APP_MODE "$prod_dir")" != test ] || fail "PROD_DIR=$prod_dir ist selbst eine Testumgebung."
