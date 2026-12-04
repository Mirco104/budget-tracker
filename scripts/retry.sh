#!/usr/bin/env bash
# Runs a command up to three times with a pause in between, for CI steps that download from the internet.
# Maven Central answers 429 (Too Many Requests) now and then while the Docker build downloads Maven and the
# dependencies; a later attempt passes. Usage: scripts/retry.sh docker build -t budget-tracker .
set -uo pipefail

for attempt in 1 2 3; do
  "$@" && exit 0
  if [ "$attempt" = 3 ]; then
    echo "Failed after $attempt attempts: $*" >&2
    exit 1
  fi
  echo "Attempt $attempt failed, retrying in $((attempt * 30)) s: $*" >&2
  sleep $((attempt * 30))
done
