#!/usr/bin/env bash
# Starts or updates the test environment with any branch (#227, docs/betrieb.md "Testumgebung"). Runs only in the test
# clone (.env with APP_MODE=test); no backup, no Caddy. Data from production: scripts/test-copy.sh.
# Usage: scripts/test-update.sh <branch>
set -euo pipefail

# Everything in a function: git checkout replaces this file while it runs, bash has read it completely before
main() {
  cd "$(dirname "$0")/.."
  # shellcheck source=test-env/common.sh
  . scripts/test-env/common.sh

  local branch="${1:-}"
  [ -n "$branch" ] || fail "Aufruf: scripts/test-update.sh <branch>"

  git fetch --prune origin
  git rev-parse --verify --quiet "origin/$branch^{commit}" >/dev/null || fail "Branch origin/$branch gibt es nicht."
  # An older branch would start on port 8080 without the badge; it needs the changes of #227 first
  git show "origin/$branch:docker-compose.yml" | grep -q 'APP_PORT' \
    || fail "Branch $branch ist älter als die Testumgebung (#227). Erst main hineinmergen."

  git checkout --detach "origin/$branch"

  APP_COMMIT=$(git rev-parse --short HEAD)
  export APP_COMMIT
  docker compose up -d --build
  echo "Testumgebung läuft mit $branch ($APP_COMMIT) auf http://localhost:$(env_value APP_PORT) (über den SSH-Tunnel)."
}

main "$@"
exit
