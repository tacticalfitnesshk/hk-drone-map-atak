#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PORT="${1:-8765}"
echo "Starting HK Drone Map Browser Preview at http://127.0.0.1:${PORT} ..."
python3 "${ROOT_DIR}/preview/server.py" "${PORT}"
