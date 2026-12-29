#!/usr/bin/env bash
# Starts backend and frontend, opens the app in the browser. Ctrl+C stops both.
set -euo pipefail
cd "$(dirname "$0")"

command -v java >/dev/null || { echo "Java wurde nicht gefunden. Bitte JDK 21 oder neuer installieren."; exit 1; }
command -v npm >/dev/null || { echo "Node.js wurde nicht gefunden. Bitte Node.js 22.12 oder neuer installieren."; exit 1; }

# Reinstall when package-lock.json changed since the last install (e.g. after git pull).
stamp=frontend/node_modules/.installed-package-lock.json
if ! cmp -s frontend/package-lock.json "$stamp"; then
  echo "Installiere Frontend-Abhängigkeiten ..."
  (cd frontend && npm ci)
  cp frontend/package-lock.json "$stamp"
fi

# Git Bash on Windows: a signal does not reach Java and Node, so their process trees are ended by Windows itself
stop() {
  if command -v taskkill >/dev/null; then
    for pid in "${backend:-}" "${frontend:-}"; do
      [ -r "/proc/$pid/winpid" ] && taskkill //T //F //PID "$(cat "/proc/$pid/winpid")" >/dev/null 2>&1 || true
    done
  fi
  kill 0
}
trap stop EXIT

echo "Starte Backend ..."
(cd backend && ./mvnw spring-boot:run) &
backend=$!

echo "Starte Frontend ..."
(cd frontend && npm run dev) &
frontend=$!

# Waits for a URL, but not forever: ends when the process behind it has stopped, e.g. with a too old JDK.
wait_for() {
  until curl -s -o /dev/null "$1"; do
    kill -0 "$2" 2>/dev/null || { echo "$3 ist beendet. Die Ursache steht oben."; exit 1; }
    sleep 1
  done
}

echo "Warte auf das Backend (http://localhost:8080) ..."
wait_for http://localhost:8080/v3/api-docs "$backend" "Das Backend"
echo "Warte auf das Frontend (http://localhost:5173) ..."
wait_for http://localhost:5173 "$frontend" "Das Frontend"

url=http://localhost:5173
if command -v open >/dev/null; then open "$url"
elif command -v xdg-open >/dev/null; then xdg-open "$url"
elif command -v start >/dev/null; then start "$url" # Git Bash on Windows
fi
echo
echo "Die App läuft unter $url. Beenden mit Strg+C."
wait
