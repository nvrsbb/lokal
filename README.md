# Lokal Prompt Studio — Galaxy Z Fold 6 Edition

Native Android (Kotlin + Jetpack Compose) **4-stage multimodal Prompt Studio** designed specifically to run **100% offline on a Samsung Galaxy Z Fold 6** (Snapdragon 8 Gen 3 · Hexagon v75 NPU · 12 GB RAM · 512 GB / 1 TB UFS 4.0) powered by **Qwen4-35B-A3B Heretic** via **[BigMoeOnEdge](https://github.com/Helldez/BigMoeOnEdge)**.

Built for unfiltered **image & video recognition**, exact **MiniMax H3 Video** prompt compilation (`T2VA`, `I2VA`, `FL2VA`, `L2VA`, and 6-section `Ref2VA`), **Krea 2 / Krea 3** photographic & reference-edit prompting, **Stage 4 closed-loop QA drift patching**, and **Phase 2 JSONL dataset logging** for future Micro-LoRA fine-tuning.

---

## Why BigMoeOnEdge on Galaxy Z Fold 6?

Standard `llama.cpp` cannot fit high-quality Qwen4-35B-A3B quants inside a 12 GB Android RAM budget (`Q4_K_M` needs ~21.9 GB resident RAM even with PLE streamed from disk, while `IQ1_M` suffers heavy quality collapse). Dedicated QNN NPU builds (`omko-ai`) target Snapdragon 8 Elite Gen 5 (`SM8850`) and are text-only.

**`Helldez/BigMoeOnEdge` (`v0.53.0+`)** solves this cleanly on Fold 6:
- Keeps dense layers + hot experts in RAM and streams cold experts + the 20.5B PLE n-gram table **losslessly** from UFS 4.0 flash (~4–6 tok/s decode, byte-identical to full RAM load).
- Accelerates prompt & image prefill on Snapdragon's **Hexagon NPU**.
- Auto-pairs **`mmproj-BF16.gguf`** vision when placed in the same folder as your GGUF.
- Exposes a local OpenAI-compatible SSE server (`http://127.0.0.1:8765`) with live `prompt_progress` and **KV-prefix reuse** across vision turns (so Stage 2 → Stage 3 never re-encodes your images).

---

## Recommended Quantizations (512 GB / 1 TB Fold 6)

Source repo: [`synthetic0x/Qwen4-35B-A3B-Heretic-GGUF`](https://huggingface.co/synthetic0x/Qwen4-35B-A3B-Heretic-GGUF)

| Quant | Disk Size | Notes for Fold 6 + BigMoeOnEdge |
| :--- | ---: | :--- |
| **`Q4_K_M`** *(Recommended default)* | 36.01 GB | Clean 4-bit baseline (`KLD 0.0901`, `88.4%` top-1); proven on 12 GB Android phones in BigMoeOnEdge `v0.52+`. |
| **`SMX4_L`** *(Highest fidelity)* | 41.19 GB | Custom dynamic 4-bit keeping attention, DeltaNet, shared experts, and PLE at `Q8_0` (`88.4%` top-1). |
| **`IQ4_XS`** *(Compact 4-bit)* | 33.58 GB | Tighter flash footprint with imatrix calibration (`KLD 0.1023`). |
| **`mmproj-BF16.gguf`** *(Required)* | 0.90 GB | 100% untouched vision encoder. **Must live in the same folder as the model GGUF.** |
| **`V2-DenseOnly.gguf`** *(Optional)* | 1.30 MiB | Rank-3 LoRA closing surviving `<think>` soft refusals. Merge offline with `scripts/merge_heretic_v2_lora.sh` for zero runtime slowdown. |

---

## Features Built Into the APK

- **Adaptive Fold 6 UI:**
  - **Unfolded inner screen (`>= 600dp`):** NavigationRail + dual-pane Pro Studio (Reference Rack & Controls on left, live NPU telemetry + Stage 2 Audit + Stage 3 Compiled Prompt on right).
  - **Folded cover screen (`< 600dp`):** Ergonomic single-pane layout with bottom navigation.
- **Stage 1 · Native On-Device Visual & Video Ingestion:**
  - Picks images and videos directly from Fold 6 gallery via Android Photo Picker.
  - EXIF-aware image downscaling (`512px` Fast / `768px` Balanced / `1024px` Micro-Texture).
  - Hardware-decoded **smart video keyframe extraction** via `MediaMetadataRetriever` (anchors opening + midpoint + closing frames plus top luma scene-change peaks, with exact `MM:SS.mmm` timestamps).
  - Automatic **8-image vision slot budget planner** matching BigMoeOnEdge's hard 8-image-per-message limit.
- **Stage 2 · Structured Visual & Motion Audit:** Audits Subject Invariants, Camera & Light Telemetry, Motion/Physics Breakdown, and Reference Conflicts.
- **Stage 3 · Target-Specific Prompt Compiler + Live Spec Validator:**
  - **MiniMax H3 Video:** Full support for `T2VA`, `I2VA`, `FL2VA`, `L2VA`, and 6-section `Ref2VA` (`subject_definitions`, `summary`, `retention_analysis`, `detailed_description`, `overall_soundscape`, `non_diegetic_music`), exact alignment lines, H3 camera motion vocabulary, `(S1)` + `<d>[Lang] ...</d>` dialogue formatting, and `IGNORE` rules.
  - **Krea 2 & Krea 3:** Clean photographic prose (Krea 2) and numbered `Image 1..N` lock/change/light edit prompts (Krea 3).
  - **On-device Spec Validator:** Instant green/amber/red checks for alignment headers, section ordering, retention tags, strictly increasing timestamps within clip duration, and balanced `<d>...</d>` blocks.
  - **KV-Prefix Reuse:** Continues the Stage 2 conversation in Stage 3 so BigMoeOnEdge skips re-encoding attached frames (or toggle **Single-Pass Fast Mode** for quickest phone turnaround).
- **Stage 4 · Closed-Loop QA:** Attach generated H3 video clips or Krea renders side-by-side with original references for 0–10 drift scoring and a drop-in **Patched v2 Prompt**.
- **Phase 2 · Local JSONL Winner Dataset:** One-tap save of verified `(audit → winning prompt)` tuples to `lokal_winners.jsonl` with Android Share Sheet export for future Phase 3 Micro-LoRA fine-tuning.

---

## Quick Start on Galaxy Z Fold 6

### 1. Build the APK
```bash
./gradlew testDebugUnitTest assembleDebug
# Output APK: app/build/outputs/apk/debug/app-debug.apk
```

### 2. Download Models & Push to Fold 6 (Optional Helper)
```bash
chmod +x scripts/*.sh
./scripts/prepare_fold6_models.sh Q4_K_M --push
```
*(Or download `app-dev-release.apk` from [BigMoeOnEdge Releases](https://github.com/Helldez/BigMoeOnEdge/releases) and the GGUF + `mmproj-BF16.gguf` directly on your Fold 6 into one folder.)*

### 3. Pair Lokal Studio with BigMoeOnEdge on Fold 6
1. Open **BigMoeOnEdge (`v0.53.0+`)** on your Fold 6 and load your `Qwen4-35B-A3B-Heretic` GGUF (`mmproj-BF16.gguf` in the same folder pairs automatically).
2. In BigMoeOnEdge **Settings → Where it runs**, leave on **Automatic** (uses Hexagon NPU prefill + lossless flash streaming).
3. In BigMoeOnEdge **Settings**, turn on **Serve on network** (keeps the local API active with an API key) and copy the displayed key.
4. Open **Lokal Studio → Engine tab**, keep `http://127.0.0.1:8765`, paste the API key, and tap **Test Connection** — verify the green **VISION** badge appears.
5. Note: Network security config restricts cleartext HTTP strictly to `127.0.0.1` / `localhost`, so zero prompts or images ever leave your Fold 6.
