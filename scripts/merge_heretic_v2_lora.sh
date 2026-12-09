#!/usr/bin/env bash
set -euo pipefail

# Offline-merges synthetic0x's 1.30 MiB Heretic V2 DenseOnly LoRA (scale 1.5)
# into a Qwen4-35B-A3B Heretic GGUF using llama-export-lora (llama.cpp b12977+).
# Merging offline eliminates dynamic LoRA decode slowdown on Galaxy Z Fold 6.
#
# Usage:
#   ./scripts/merge_heretic_v2_lora.sh <base-heretic.gguf> <v2-denseonly-lora.gguf> <output-merged.gguf> [scale]

BASE_GGUF="${1:?Usage: $0 <base-heretic.gguf> <v2-denseonly-lora.gguf> <output-merged.gguf> [scale]}"
LORA_GGUF="${2:?Missing V2 DenseOnly LoRA GGUF path}"
OUT_GGUF="${3:?Missing output merged GGUF path}"
SCALE="${4:-1.5}"

if ! command -v llama-export-lora >/dev/null 2>&1; then
  echo "Error: llama-export-lora not found on PATH. Build llama.cpp (b12977+) first." >&2
  exit 1
fi

echo "==> Merging ${LORA_GGUF} (scale=${SCALE}) into ${BASE_GGUF}..."
llama-export-lora \
  -m "${BASE_GGUF}" \
  --lora-scaled "${LORA_GGUF}:${SCALE}" \
  -o "${OUT_GGUF}"

echo "==> Merged GGUF written to: ${OUT_GGUF}"
echo "Reminder: keep mmproj-BF16.gguf in the same folder as $(basename "${OUT_GGUF}") on your Fold 6."
