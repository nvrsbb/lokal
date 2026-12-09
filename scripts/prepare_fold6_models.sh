#!/usr/bin/env bash
set -euo pipefail

# Downloads Qwen4-35B-A3B Heretic GGUF + mmproj-BF16 + BigMoeOnEdge v0.53.0 APK
# into one folder and optionally pushes everything to a Samsung Galaxy Z Fold 6 via ADB.
#
# Usage:
#   ./scripts/prepare_fold6_models.sh [QUANT] [--push]
#
# Recommended quants for 512 GB / 1 TB Galaxy Z Fold 6:
#   Q4_K_M   (36.01 GB) - Standard 4-bit, great balance of quality & flash-streaming speed (default)
#   SMX4_L   (41.19 GB) - Custom dynamic 4-bit (Q8_0 attention/DeltaNet/shared-expert/PLE)
#   IQ4_XS   (33.58 GB) - Compact imatrix 4-bit
#   SMX3_XL  (30.76 GB) - Dynamic 3-bit with Q8_0 non-expert backbone

QUANT="${1:-Q4_K_M}"
PUSH_TO_FOLD6="${2:-}"
OUT_DIR="${OUT_DIR:-./downloads/Qwen4-35B-A3B-Heretic}"
FOLD6_MODEL_DIR="/sdcard/Download/LokalModels/Qwen4-35B-A3B-Heretic"
BMOE_TAG="v0.53.0"
HF_REPO="synthetic0x/Qwen4-35B-A3B-Heretic-GGUF"

mkdir -p "${OUT_DIR}"

echo "==> Quant selected: ${QUANT}"
echo "==> Output folder:  ${OUT_DIR}"

if command -v hf >/dev/null 2>&1; then
  HF_BIN="hf"
elif command -v huggingface-cli >/dev/null 2>&1; then
  HF_BIN="huggingface-cli"
else
  echo "Error: install huggingface_hub CLI first: pipx install huggingface_hub" >&2
  exit 1
fi

echo "==> Downloading ${HF_REPO} (${QUANT}) + mmproj-BF16 + V2 DenseOnly LoRA..."
"${HF_BIN}" download "${HF_REPO}" \
  --include "*${QUANT}*.gguf" "*mmproj*.gguf" "*V2-DenseOnly*.gguf" \
  --local-dir "${OUT_DIR}"

echo "==> Downloading BigMoeOnEdge ${BMOE_TAG} Android APK..."
curl -fL \
  "https://github.com/Helldez/BigMoeOnEdge/releases/download/${BMOE_TAG}/app-dev-release.apk" \
  -o "${OUT_DIR}/BigMoeOnEdge-${BMOE_TAG}.apk"

echo ""
echo "Files ready in ${OUT_DIR}:"
ls -lh "${OUT_DIR}"

if [[ "${PUSH_TO_FOLD6}" == "--push" ]]; then
  echo ""
  echo "==> Checking ADB connection to Galaxy Z Fold 6..."
  adb get-state >/dev/null

  echo "==> Installing BigMoeOnEdge ${BMOE_TAG} APK..."
  adb install -r "${OUT_DIR}/BigMoeOnEdge-${BMOE_TAG}.apk"

  echo "==> Creating ${FOLD6_MODEL_DIR} and pushing GGUF + mmproj (USB 3 cable recommended)..."
  adb shell mkdir -p "${FOLD6_MODEL_DIR}"
  for f in "${OUT_DIR}"/*.gguf; do
    echo "    Pushing $(basename "$f")..."
    adb push "$f" "${FOLD6_MODEL_DIR}/"
  done

  if [[ -f "./app/build/outputs/apk/debug/app-debug.apk" ]]; then
    echo "==> Installing Lokal Prompt Studio APK..."
    adb install -r "./app/build/outputs/apk/debug/app-debug.apk"
  fi

  echo ""
  echo "Done! Next on your Galaxy Z Fold 6:"
  echo "1. Open BigMoeOnEdge -> Models -> Import/Browse ${FOLD6_MODEL_DIR}"
  echo "2. Load the ${QUANT} GGUF (BigMoeOnEdge auto-pairs mmproj-BF16.gguf from the same folder)"
  echo "3. BigMoeOnEdge Settings -> Where it runs -> Automatic (Hexagon NPU prefill)"
  echo "4. BigMoeOnEdge Settings -> Serve on network -> ON -> Copy API Key"
  echo "5. Open Lokal Studio -> Engine tab -> paste API Key -> Test Connection"
fi
