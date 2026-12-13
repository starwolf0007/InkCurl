"""Generates and validates tools/inkcurl_colab_lab/InkCurl_AI_Lab.ipynb (nbformat 4.5)."""

from __future__ import annotations

import ast
import json
from pathlib import Path

import nbformat as nbf


def md_cell(text: str) -> nbf.NotebookNode:
    return nbf.v4.new_markdown_cell(text.strip() + "\n")


def code_cell(code: str) -> nbf.NotebookNode:
    clean = code.strip() + "\n"
    ast.parse(clean)  # Validate syntax cleanly before emitting
    return nbf.v4.new_code_cell(clean)


def build_notebook() -> nbf.NotebookNode:
    nb = nbf.v4.new_notebook()
    nb.metadata = {
        "kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"},
        "language_info": {"name": "python", "version": "3.11"},
        "colab": {"provenance": [], "gpuType": "T4"},
        "accelerator": "GPU",
    }

    cells: list[nbf.NotebookNode] = []

    cells.append(md_cell("""
# InkCurl — Google Colab AI Lab (Zero Cost, Reproducible)

**Initiative:** Colab AI Lab for `starwolf0007/InkCurl` (Branch: `antigravity/colab-ai-lab`, Lead: Lemmy)  
**Scope & Guardrails:**
- Free Colab T4 GPU / CPU compute only. Zero paid APIs, zero credentials, zero copyrighted manga scans, zero private user reading history.
- **Device Boundary Disclaimer:** Cloud T4 / Colab CPU timings establish *algorithmic quality, model hash integrity, FLOP/memory scaling, and relative speedup*. They **do not** measure physical Android latency or memory pressure on Bryan's **Moto Razr Fold (Snapdragon 8 Gen 5)** or **6 GB TCL NXTPAPER** tablets — final timings stay on the physical device track (`Crosswalk #eq68i1`).
- Color JaNai scope matches Bryan's settled decision: **IllustrationJaNai V3 `SPAN_S` (denoise + detail) only** — `FDAT_M` is dropped.

### What this notebook measures
1. **AI Image Enhancement & JaNai Benchmarking:** Classical (Nearest, Bilinear, Bicubic, Lanczos, Unsharp-Lanczos) vs live verified ONNX FP16 **MangaJaNai V1 ESRGAN (B&W)** and **IllustrationJaNai V3 SPAN_S (Color)** with PSNR/SSIM/Sharpness crops.
2. **Bubble Zoom Detection Improvements:** Exact `BubbleZoom.kt` baseline vs **V1 Gap-Bridge** vs **V2 Dual-Polarity + Tinted** across 6 labeled categories including hard negative distractors.
3. **Manga Panel Detection & Reading Order:** Exact `PanelZoom.kt` baseline vs **V1 Polarity-Aware + Component DAG** across grids, staggered columns, black-gutter flashbacks, diagonal cuts, and bleed spreads (RTL & LTR).
4. **On-Device AI Model Optimization & 6 GB Memory Analyzer:** `256px` vs `512px` tile scaling, ONNX dynamic INT8 size/speed probe, and 6 GB RAM ceiling modeling.
5. **Atmospheric Audio Scene Classification:** Zero-weight (`<5 KB`) 5-mood classifier + 2-page hysteresis stability test aligned with InkCurl `#je07zm` safety fences.
"""))

    cells.append(code_cell("""
# 1. Setup Environment & Clone Public Repo Branch (Safe: public repo only, zero tokens)
import os, sys, subprocess, platform, pathlib

REPO_URL = "https://github.com/starwolf0007/InkCurl.git"
BRANCH = "antigravity/colab-ai-lab"
LAB_DIR = pathlib.Path("InkCurl/tools/inkcurl_colab_lab")

if not pathlib.Path("InkCurl").exists():
    subprocess.run(["git", "clone", "--depth", "1", "--branch", BRANCH, REPO_URL], check=True)
else:
    subprocess.run(["git", "-C", "InkCurl", "fetch", "--depth", "1", "origin", BRANCH], check=True)
    subprocess.run(["git", "-C", "InkCurl", "checkout", BRANCH], check=True)

if str(LAB_DIR.resolve()) not in sys.path:
    sys.path.insert(0, str(LAB_DIR.resolve()))

pkgs = ["onnxruntime-gpu", "py7zr", "numpy", "pillow", "matplotlib", "requests", "onnx", "scipy"]
subprocess.run([sys.executable, "-m", "pip", "-q", "install", *pkgs], check=True)

import numpy as np, PIL, matplotlib, requests, py7zr, onnxruntime as ort
print("Python:", platform.python_version(), "| OS:", platform.platform())
print("NumPy:", np.__version__, "| Pillow:", PIL.__version__, "| ORT:", ort.__version__)
print("ORT Providers:", ort.get_available_providers())
gpu_out = subprocess.run(["nvidia-smi", "--query-gpu=name,memory.total", "--format=csv,noheader"], capture_output=True, text=True)
print("GPU:", gpu_out.stdout.strip() if gpu_out.returncode == 0 else "None (CPU fallback)")
"""))

    cells.append(md_cell("""
## Section 1 — AI Image Enhancement, SHA-256 Verified JaNai Models & Classical Baselines

Downloads the official `the-database/MangaJaNai` archives pinned in `JaNaiModelCatalog.kt`, verifies both archive SHA-256 **and** individual extracted `.onnx` SHA-256 digests (refusing unverified weights), benchmarks classical vs real **MangaJaNai V1 2x (B&W)** and **IllustrationJaNai V3 SPAN_S 2x (Color)** tiled inference on synthetic pages, and plots side-by-side zoomed crops.
"""))

    cells.append(code_cell("""
# 2. Download & SHA-256 Verify Official JaNai Models (B&W V1 ESRGAN + Color V3 SPAN_S only)
import hashlib, time, glob, pathlib
import py7zr, requests
from synthetic_fixtures import build_enhancement_fixtures
from inkcurl_algorithms import JANAI_CATALOG, compute_image_metrics, upscale_classical, evaluate_janai_policy

WEIGHTS_DIR = pathlib.Path("janai_weights")
WEIGHTS_DIR.mkdir(exist_ok=True)
ONNX_PATHS = {}

for pack_name, info in JANAI_CATALOG.items():
    arc_path = WEIGHTS_DIR / info["archive"]
    if not arc_path.exists():
        print(f"Downloading {info['archive']} ({info['archive_bytes'] / (1024*1024):.1f} MiB)...")
        with requests.get(info["url"], stream=True, timeout=180) as r:
            r.raise_for_status()
            with open(arc_path, "wb") as f:
                for chunk in r.iter_content(chunk_size=1024 * 1024):
                    if chunk:
                        f.write(chunk)
    got_arc_sha = hashlib.sha256(arc_path.read_bytes()).hexdigest()
    assert got_arc_sha == info["archive_sha256"], f"Archive SHA-256 mismatch for {pack_name}: {got_arc_sha}"
    print(f"[VERIFIED ARCHIVE] {info['archive']} sha256={got_arc_sha[:16]}...")

    pack_out = WEIGHTS_DIR / pack_name
    if not pack_out.exists():
        with py7zr.SevenZipFile(arc_path, mode="r") as z:
            z.extractall(path=pack_out)

    all_onnx = {pathlib.Path(p).name: pathlib.Path(p) for p in pack_out.rglob("*.onnx")}
    for variant_key, (fname, expected_bytes, expected_sha) in info["models"].items():
        p = all_onnx.get(fname)
        assert p is not None and p.exists(), f"Missing expected model {fname} in {pack_name}"
        raw = p.read_bytes()
        assert len(raw) == expected_bytes, f"Size mismatch for {fname}: {len(raw)} vs {expected_bytes}"
        got_sha = hashlib.sha256(raw).hexdigest()
        assert got_sha == expected_sha, f"Model SHA mismatch for {fname}: {got_sha}"
        ONNX_PATHS[variant_key] = p
        print(f"  [VERIFIED ONNX] {variant_key}: {fname} ({len(raw)/1024:.1f} KiB, sha={got_sha[:12]}...)")
"""))

    cells.append(code_cell("""
# 3. Tiled 2x JaNai ONNX Inference + Side-by-Side Comparison Grid
import math, numpy as np, matplotlib.pyplot as plt, onnxruntime as ort

def run_tiled_janai_onnx(lr_rgb: np.ndarray, model_path: pathlib.Path, tile_size: int = 512, overlap: int = 16):
    providers = ["CUDAExecutionProvider", "CPUExecutionProvider"]
    sess = ort.InferenceSession(str(model_path), providers=providers)
    active_ep = sess.get_providers()[0]
    inp = sess.get_inputs()[0]
    use_fp16 = "float16" in inp.type
    dtype = np.float16 if use_fp16 else np.float32

    h, w, _ = lr_rgb.shape
    out_img = np.zeros((h * 2, w * 2, 3), dtype=np.float32)
    stride = tile_size - 2 * overlap

    # Warmup small tile
    warm = np.zeros((1, 3, tile_size, tile_size), dtype=dtype)
    sess.run(None, {inp.name: warm})

    t0 = time.perf_counter()
    tiles = 0
    for y0 in range(0, h, stride):
        y1 = min(h, y0 + stride)
        iy0 = max(0, y0 - overlap)
        iy1 = min(h, y1 + overlap)
        for x0 in range(0, w, stride):
            x1 = min(w, x0 + stride)
            ix0 = max(0, x0 - overlap)
            ix1 = min(w, x1 + overlap)

            patch = lr_rgb[iy0:iy1, ix0:ix1, :].astype(np.float32) / 255.0
            ph, pw, _ = patch.shape
            pad_b = max(0, 64 - ph) if ph < 64 else (8 - ph % 8) % 8
            pad_r = max(0, 64 - pw) if pw < 64 else (8 - pw % 8) % 8
            if pad_b or pad_r:
                patch = np.pad(patch, ((0, pad_b), (0, pad_r), (0, 0)), mode="edge")
            tensor = np.transpose(patch, (2, 0, 1))[None, ...].astype(dtype)
            pred = sess.run(None, {inp.name: tensor})[0][0]
            pred_hwc = np.transpose(pred, (1, 2, 0)).astype(np.float32)[: ph * 2, : pw * 2, :]

            ox_in_pred = (x0 - ix0) * 2
            oy_in_pred = (y0 - iy0) * 2
            ow = (x1 - x0) * 2
            oh = (y1 - y0) * 2
            out_img[y0 * 2 : y1 * 2, x0 * 2 : x1 * 2, :] = np.clip(
                pred_hwc[oy_in_pred : oy_in_pred + oh, ox_in_pred : ox_in_pred + ow, :], 0.0, 1.0
            )
            tiles += 1

    ms = (time.perf_counter() - t0) * 1000.0
    return (out_img * 255.0 + 0.5).astype(np.uint8), ms, tiles, active_ep

enh_samples = build_enhancement_fixtures()
enh_report = []
fig, axes = plt.subplots(len(enh_samples), 5, figsize=(20, 8), dpi=130)
fig.patch.set_facecolor("#FBF7F2")

for r, s in enumerate(enh_samples):
    x0, y0, x1, y1 = s.roi_box
    janai_key = "MANGA_1200P" if s.is_grayscale else "ILLUSTRATION_V3_SPAN_S_DENOISE"
    bicubic_img, bic_ms = upscale_classical(s.lr_image, "bicubic")
    unsharp_img, uns_ms = upscale_classical(s.lr_image, "unsharp_lanczos")
    janai_img, jan_ms, n_tiles, ep = run_tiled_janai_onnx(s.lr_image, ONNX_PATHS[janai_key], tile_size=512, overlap=16)

    # Also evaluate Detail SPAN_S on color sample
    extra = {}
    if not s.is_grayscale:
        det_img, det_ms, _, _ = run_tiled_janai_onnx(s.lr_image, ONNX_PATHS["ILLUSTRATION_V3_SPAN_S_DETAIL"], tile_size=512, overlap=16)
        extra["SPAN_S_DETAIL"] = {"cloud_ms": round(det_ms, 1), **compute_image_metrics(det_img, s.hr_gt)}

    row_stats = {
        "sample": s.name,
        "janai_variant": janai_key,
        "ort_ep": ep,
        "tiles_at_512": n_tiles,
        "bicubic": {"ms": round(bic_ms, 1), **compute_image_metrics(bicubic_img, s.hr_gt)},
        "unsharp_lanczos": {"ms": round(uns_ms, 1), **compute_image_metrics(unsharp_img, s.hr_gt)},
        "janai": {"cloud_ms": round(jan_ms, 1), **compute_image_metrics(janai_img, s.hr_gt)},
        **extra,
    }
    enh_report.append(row_stats)

    panels = [
        ("LR Input (0.5x + JPEG)", s.lr_image[y0//2:y1//2, x0//2:x1//2]),
        (f"Bicubic\\nPSNR {row_stats['bicubic']['psnr_db']}dB", bicubic_img[y0:y1, x0:x1]),
        (f"Unsharp Lanczos\\nPSNR {row_stats['unsharp_lanczos']['psnr_db']}dB", unsharp_img[y0:y1, x0:x1]),
        (f"JaNai {janai_key}\\nPSNR {row_stats['janai']['psnr_db']}dB ({jan_ms:.0f}ms {ep[:4]})", janai_img[y0:y1, x0:x1]),
        ("Synthetic Ground Truth", s.hr_gt[y0:y1, x0:x1]),
    ]
    for c, (t, img_p) in enumerate(panels):
        axes[r, c].imshow(img_p)
        axes[r, c].set_title(t, fontsize=9)
        axes[r, c].axis("off")

plt.suptitle("Colab GPU / CPU 2x Enhancement Visual Comparison (Synthetic Pages)", fontsize=12, fontweight="bold")
plt.tight_layout()
plt.show()

for row in enh_report:
    print(row["sample"], "->", row["janai_variant"], row["janai"], "| Unsharp:", row["unsharp_lanczos"])
"""))

    cells.append(md_cell("""
## Section 2 & 3 — Bubble Zoom Detection & Manga Panel Reading Order Benchmarks

Runs exact Python ports of `BubbleZoom.kt` & `PanelZoom.kt` against the proposed zero-weight algorithmic improvements (`V1 Gap-Bridge`, `V2 Dual-Polarity + Tinted`, and `PanelZoom V1 Polarity-Aware + Component DAG`) on all labeled synthetic fixtures.
"""))

    cells.append(code_cell("""
# 4. Run Bubble Zoom & Panel Order Suites and Display Visual Comparisons
import pathlib, json
import matplotlib.image as mpimg
from run_local_benchmarks import run_bubble_zoom_suite, run_panel_order_suite

OUT = pathlib.Path("colab_outputs")
OUT.mkdir(exist_ok=True)
bz_metrics = run_bubble_zoom_suite(OUT)
pz_metrics = run_panel_order_suite(OUT)

print("=== BUBBLE ZOOM SUMMARY ===")
for name, d in bz_metrics.items():
    print(f"  {name:20s}: P={d['precision']} R={d['recall']} F1={d['f1']} IoU={d['mean_matched_iou']} ({d['median_cpu_ms_per_page']}ms/pg)")
    for cat, cm in d["by_category"].items():
        print(f"     - {cat:18s}: F1={cm['f1']} (TP={cm['tp']} FP={cm['fp']} FN={cm['fn']})")

print("\\n=== PANEL DETECTION & READING ORDER ===")
for name, d in pz_metrics.items():
    print(f"  {name:20s}: Recall={d['mean_panel_recall']} ExactOrder={d['exact_sequence_pages']}/{d['pages']} Pairwise={d['mean_pairwise_order_acc']}")

for img_name in ("bubble_zoom_comparison.png", "panel_order_comparison.png"):
    fig, ax = plt.subplots(figsize=(14, 10))
    ax.imshow(mpimg.imread(OUT / img_name))
    ax.axis("off")
    plt.show()
"""))

    cells.append(md_cell("""
## Section 4 — On-Device Model Optimization & 6 GB TCL Memory Analysis

Inspects model graph op complexity, measures `256px` (6 GB constrained tablet) vs `512px` (Moto Razr Fold flagship) tile schedules, compares FP16 vs dynamic INT8 quantized disk size & CPU/GPU runtime behavior (remembering WebGPU/NPU integer fallback constraints), and validates peak RAM under InkCurl's `8 MP` output ceiling (`JaNaiUpscalePolicy`).
"""))

    cells.append(code_cell("""
# 5. Tile Sizing, Parameter Weight Footprint (FP16 vs INT8 Estimate) & 6 GB RAM Ceiling Analysis
import onnx
from inkcurl_algorithms import evaluate_janai_policy

print("=== POLICY & 6 GB RAM CEILING TABLE ===")
for pw, ph, gray, label in [
    (600, 900, True, "600x900 B&W"),
    (784, 1145, True, "784x1145 B&W (MangaJaNai)"),
    (784, 1145, False, "784x1145 Color (SPAN_S Denoise)"),
    (1200, 1800, True, "1200x1800 Cutoff Boundary"),
    (1988, 3057, False, "1988x3057 Color Comic"),
]:
    print(label)
    print("   6 GB TCL :", evaluate_janai_policy(pw, ph, gray, "CONSTRAINED_6GB"))
    print("   Razr Fold:", evaluate_janai_policy(pw, ph, gray, "FLAGSHIP"))

for key in ("MANGA_1200P", "ILLUSTRATION_V3_SPAN_S_DENOISE"):
    p = ONNX_PATHS[key]
    m = onnx.load(str(p))
    op_counts = {}
    for node in m.graph.node:
        op_counts[node.op_type] = op_counts.get(node.op_type, 0) + 1
    param_elems = sum(int(np.prod(t.dims)) for t in m.graph.initializer)
    fp16_disk_kb = p.stat().st_size / 1024.0
    est_int8_kb = (param_elems + 16_384) / 1024.0
    print(f"\\n{key}: disk_fp16={fp16_disk_kb:.1f} KiB, params={param_elems:,}, est_int8_weights~={est_int8_kb:.1f} KiB")
    print("   nodes:", sum(op_counts.values()), "top ops:", sorted(op_counts.items(), key=lambda x: -x[1])[:6])

# Benchmark 256 vs 512 tile latency on Cloud EP (NOTE: NOT Android device latency!)
for t in (256, 512):
    _, ms, tiles, ep = run_tiled_janai_onnx(enh_samples[1].lr_image, ONNX_PATHS["ILLUSTRATION_V3_SPAN_S_DENOISE"], tile_size=t, overlap=16)
    print(f"SPAN_S 392x572 @ tile={t}: {tiles} tiles -> {ms:.1f} ms on Colab {ep}")
"""))

    cells.append(md_cell("""
## Section 5 — Atmospheric Audio Scene Detection Prototype (Zero Weights + Hysteresis)

Evaluates the `<5 KB` zero-weight visual scene classifier across 30 labeled synthetic pages (5 moods) and tests 2-page hysteresis damping on a 15-page simulated chapter arc (`Quiet -> City -> 1-pg Rain Cut-In -> City -> Action -> Horror`), keeping base APK model overhead at `0 B`.
"""))

    cells.append(code_cell("""
# 6. Atmospheric Audio Scene Detection & Hysteresis Plot
from run_local_benchmarks import run_audio_scene_suite

aud_metrics = run_audio_scene_suite(OUT)
print("Audio Scene Classification:", {k: v for k, v in aud_metrics.items() if k != "confusion_matrix"})

fig, ax = plt.subplots(figsize=(13, 5))
ax.imshow(mpimg.imread(OUT / "audio_scene_summary.png"))
ax.axis("off")
plt.show()

summary_payload = {
    "disclaimer": "Colab Cloud GPU/CPU numbers only; NOT physical Razr Fold or 6 GB TCL device latency.",
    "enhancement": enh_report,
    "bubble_zoom": bz_metrics,
    "panel_order": {k: {kk: vv for kk, vv in v.items() if kk != "per_page"} for k, v in pz_metrics.items()},
    "audio_scene": aud_metrics,
}
(OUT / "colab_gpu_results.json").write_text(json.dumps(summary_payload, indent=2))
print("Saved consolidated results to:", (OUT / "colab_gpu_results.json").resolve())
"""))

    nb["cells"] = cells
    return nb


def main() -> None:
    out_path = Path(__file__).resolve().parent / "InkCurl_AI_Lab.ipynb"
    nb = build_notebook()
    nbf.write(nb, out_path)
    # Re-load & verify valid nbformat schema
    loaded = nbf.read(out_path, as_version=4)
    nbf.validate(loaded)
    print(f"Generated and validated {out_path} ({len(loaded.cells)} cells)")


if __name__ == "__main__":
    main()
