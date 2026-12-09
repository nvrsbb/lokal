#!/usr/bin/env bash
set -euo pipefail

# Optional headless Termux launcher for bmoe-server on Galaxy Z Fold 6
# (Alternative to running the BigMoeOnEdge Android APK with "Serve on network" enabled.)
#
# Prerequisites in Termux on Fold 6:
#   termux-setup-storage
#   Build BigMoeOnEdge natively in Termux or place arm64 bmoe-server on PATH
#   Keep model GGUF and mmproj-BF16.gguf in the same folder.

MODEL_PATH="${1:-/sdcard/Download/LokalModels/Qwen4-35B-A3B-Heretic/Qwen4-35B-A3B-Heretic-Q4_K_M.gguf}"
PORT="${PORT:-8765}"
CTX="${CTX:-16384}"

if ! command -v bmoe-server >/dev/null 2>&1; then
  echo "Error: bmoe-server not found in Termux PATH." >&2
  echo "Tip: Using the official BigMoeOnEdge v0.53.0 Android APK is easier and includes Hexagon NPU prefill." >&2
  exit 1
fi

echo "==> Launching on-device bmoe-server on 127.0.0.1:${PORT} (ctx=${CTX})..."
exec bmoe-server \
  --host 127.0.0.1 \
  --port "${PORT}" \
  --auto \
  -m "${MODEL_PATH}" \
  -c "${CTX}"
