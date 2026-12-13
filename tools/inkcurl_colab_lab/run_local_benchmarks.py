"""Runs all 5 InkCurl Google Colab AI Lab benchmark suites locally on CPU.

Generates:
- outputs/benchmark_results_local_cpu.json
- outputs/enhancement_comparison.png
- outputs/bubble_zoom_comparison.png
- outputs/panel_order_comparison.png
- outputs/audio_scene_summary.png

All device-specific Razr Fold / 6 GB TCL latency & RAM numbers are explicitly marked
as non-device analytical/CPU measurements requiring physical hardware validation.
"""

from __future__ import annotations

import json
import os
import platform
import resource
import sys
import time
from pathlib import Path
from typing import Any

import matplotlib

matplotlib.use("Agg")
import matplotlib.patches as patches
import matplotlib.pyplot as plt
import numpy as np
import PIL

from inkcurl_algorithms import (
    AUDIO_MOODS,
    ChapterAudioHysteresis,
    JANAI_CATALOG,
    benchmark_ort_synthetic_conv_net,
    classify_audio_scene,
    compute_image_metrics,
    detect_bubbles_baseline,
    detect_bubbles_v1_gap_bridge,
    detect_bubbles_v2_dual_polarity,
    detect_panels_baseline,
    detect_panels_v1_polarity_dag,
    evaluate_janai_policy,
    upscale_classical,
)
from synthetic_fixtures import (
    build_audio_scene_fixtures,
    build_bubble_zoom_fixtures,
    build_enhancement_fixtures,
    build_panel_fixtures,
)


def _box_iou(a: tuple[int, int, int, int], b: tuple[int, int, int, int]) -> float:
    ax0, ay0, ax1, ay1 = a
    bx0, by0, bx1, by1 = b
    ix = max(0, min(ax1, bx1) - max(ax0, bx0))
    iy = max(0, min(ay1, by1) - max(ay0, by0))
    inter = ix * iy
    if inter == 0:
        return 0.0
    union = (ax1 - ax0) * (ay1 - ay0) + (bx1 - bx0) * (by1 - by0) - inter
    return inter / float(max(1, union))


def _eval_detection(
    preds: list[tuple[int, int, int, int]],
    gts: list[tuple[int, int, int, int]],
    iou_thresh: float = 0.50,
) -> tuple[int, int, int, list[float]]:
    matched_gt: set[int] = set()
    matched_ious: list[float] = []
    tp = 0
    for p in preds:
        best_j = -1
        best_iou = 0.0
        for j, g in enumerate(gts):
            if j in matched_gt:
                continue
            iou = _box_iou(p, g)
            if iou >= iou_thresh and iou > best_iou:
                best_iou = iou
                best_j = j
        if best_j >= 0:
            matched_gt.add(best_j)
            matched_ious.append(best_iou)
            tp += 1
    fp = len(preds) - tp
    fn = len(gts) - tp
    return tp, fp, fn, matched_ious


def run_enhancement_suite(out_dir: Path) -> dict[str, Any]:
    samples = build_enhancement_fixtures()
    methods = ["nearest", "bilinear", "bicubic", "lanczos", "unsharp_lanczos"]
    results: list[dict[str, Any]] = []

    fig, axes = plt.subplots(len(samples), 6, figsize=(21, 7.5), dpi=140)
    fig.patch.set_facecolor("#FBF7F2")

    for row_idx, sample in enumerate(samples):
        x0, y0, x1, y1 = sample.roi_box
        sample_entry: dict[str, Any] = {
            "sample": sample.name,
            "is_grayscale": sample.is_grayscale,
            "lr_shape": f"{sample.lr_image.shape[1]}x{sample.lr_image.shape[0]}",
            "hr_shape": f"{sample.hr_gt.shape[1]}x{sample.hr_gt.shape[0]}",
            "policy_6gb_tcl": evaluate_janai_policy(
                sample.policy_test_width, sample.policy_test_height, sample.is_grayscale, "CONSTRAINED_6GB"
            ),
            "policy_razr_fold": evaluate_janai_policy(
                sample.policy_test_width, sample.policy_test_height, sample.is_grayscale, "FLAGSHIP"
            ),
            "methods": {},
        }

        panels_to_plot: list[tuple[str, np.ndarray]] = [("LR Input (Nearest preview)", sample.lr_image)]
        for m in methods:
            pred, ms = upscale_classical(sample.lr_image, m, scale=2)
            full_metrics = compute_image_metrics(pred, sample.hr_gt)
            crop_metrics = compute_image_metrics(pred[y0:y1, x0:x1], sample.hr_gt[y0:y1, x0:x1])
            sample_entry["methods"][m] = {
                "cpu_ms": round(ms, 2),
                "full": full_metrics,
                "roi_crop": crop_metrics,
            }
            if m in ("bilinear", "bicubic", "lanczos", "unsharp_lanczos"):
                panels_to_plot.append(
                    (f"{m}\nPSNR {full_metrics['psnr_db']}dB / Sharp {crop_metrics['sharpness_ratio']}", pred[y0:y1, x0:x1])
                )
        panels_to_plot.append(("Ground Truth (Synthetic HR)", sample.hr_gt[y0:y1, x0:x1]))

        # Fill first LR preview cropped to matching LR ROI
        lr_crop = sample.lr_image[y0 // 2 : y1 // 2, x0 // 2 : x1 // 2]
        panels_to_plot[0] = ("LR Input (0.5x + Blur + JPEG)", lr_crop)

        for col_idx, (title, img_patch) in enumerate(panels_to_plot):
            ax = axes[row_idx, col_idx]
            ax.imshow(img_patch)
            ax.set_title(title, fontsize=9, color="#100F12")
            ax.axis("off")

        results.append(sample_entry)

    # Full policy table including 1988x3057 color & 1600x2400 skip boundaries
    policy_matrix = [
        {"page": "600x900 B&W", "tcl_6gb": evaluate_janai_policy(600, 900, True, "CONSTRAINED_6GB"), "razr": evaluate_janai_policy(600, 900, True, "FLAGSHIP")},
        {"page": "784x1145 B&W (MangaJaNai)", "tcl_6gb": evaluate_janai_policy(784, 1145, True, "CONSTRAINED_6GB"), "razr": evaluate_janai_policy(784, 1145, True, "FLAGSHIP")},
        {"page": "784x1145 Color (SPAN_S Denoise)", "tcl_6gb": evaluate_janai_policy(784, 1145, False, "CONSTRAINED_6GB"), "razr": evaluate_janai_policy(784, 1145, False, "FLAGSHIP")},
        {"page": "1000x1450 Color (SPAN_S Detail)", "tcl_6gb": evaluate_janai_policy(1000, 1450, False, "CONSTRAINED_6GB", color_detail=True), "razr": evaluate_janai_policy(1000, 1450, False, "FLAGSHIP", color_detail=True)},
        {"page": "1200x1800 Digital (Skip Cutoff)", "tcl_6gb": evaluate_janai_policy(1200, 1800, True, "CONSTRAINED_6GB"), "razr": evaluate_janai_policy(1200, 1800, True, "FLAGSHIP")},
        {"page": "1988x3057 Color Comic (Skip)", "tcl_6gb": evaluate_janai_policy(1988, 3057, False, "CONSTRAINED_6GB"), "razr": evaluate_janai_policy(1988, 3057, False, "FLAGSHIP")},
    ]

    fig.suptitle(
        "InkCurl 2x Enhancement Visual Crops (Local CPU Classical + Edge-Sharpening Baselines; JaNai Neural Runs in Colab T4)",
        fontsize=12,
        fontweight="bold",
        color="#100F12",
    )
    plt.tight_layout()
    fig.savefig(out_dir / "enhancement_comparison.png", dpi=140)
    plt.close(fig)

    return {
        "samples": results,
        "policy_matrix": policy_matrix,
        "catalog_summary": {
            pack: {
                "archive": info["archive"],
                "archive_mib": round(info["archive_bytes"] / (1024 * 1024), 2),
                "models": {k: {"file": v[0], "size_kb": round(v[1] / 1024, 1)} for k, v in info["models"].items()},
            }
            for pack, info in JANAI_CATALOG.items()
        },
        "ort_probe": benchmark_ort_synthetic_conv_net(),
    }


def run_bubble_zoom_suite(out_dir: Path) -> dict[str, Any]:
    fixtures = build_bubble_zoom_fixtures()
    detectors = {
        "inkcurl_baseline": detect_bubbles_baseline,
        "v1_gap_bridge": detect_bubbles_v1_gap_bridge,
        "v2_dual_polarity": detect_bubbles_v2_dual_polarity,
    }

    summary: dict[str, Any] = {}
    visual_samples: list[tuple[str, np.ndarray, list[tuple[int, int, int, int]], dict[str, list[tuple[int, int, int, int]]]]] = []
    wanted_visual = {"broken_outline", "dark_inverted", "tinted_screentone", "hard_negatives"}
    seen_cats: set[str] = set()

    for det_name, det_fn in detectors.items():
        per_cat: dict[str, dict[str, Any]] = {}
        tot_tp = tot_fp = tot_fn = 0
        all_ious: list[float] = []
        latencies_ms: list[float] = []

        for page in fixtures:
            gt_boxes = [b.box for b in page.gt_bubbles]
            t0 = time.perf_counter()
            preds = det_fn(page.image)
            dt_ms = (time.perf_counter() - t0) * 1000.0
            latencies_ms.append(dt_ms)

            tp, fp, fn, ious = _eval_detection(preds, gt_boxes, iou_thresh=0.50)
            tot_tp += tp
            tot_fp += fp
            tot_fn += fn
            all_ious.extend(ious)

            cat_entry = per_cat.setdefault(page.category, {"tp": 0, "fp": 0, "fn": 0, "ious": []})
            cat_entry["tp"] += tp
            cat_entry["fp"] += fp
            cat_entry["fn"] += fn
            cat_entry["ious"].extend(ious)

            if page.category in wanted_visual and page.category not in seen_cats and det_name == "inkcurl_baseline":
                visual_samples.append((page.category, page.image, gt_boxes, {det_name: preds}))
                seen_cats.add(page.category)
            elif page.category in wanted_visual and det_name != "inkcurl_baseline":
                for cat, _, _, det_map in visual_samples:
                    if cat == page.category and det_name not in det_map:
                        det_map[det_name] = preds

        prec = tot_tp / float(max(1, tot_tp + tot_fp))
        rec = tot_tp / float(max(1, tot_tp + tot_fn))
        f1 = (2 * prec * rec / (prec + rec)) if (prec + rec) > 0 else 0.0
        cat_out = {}
        for cat, ce in per_cat.items():
            cp = ce["tp"] / float(max(1, ce["tp"] + ce["fp"]))
            cr = ce["tp"] / float(max(1, ce["tp"] + ce["fn"]))
            cf1 = (2 * cp * cr / (cp + cr)) if (cp + cr) > 0 else 0.0
            cat_out[cat] = {
                "tp": ce["tp"],
                "fp": ce["fp"],
                "fn": ce["fn"],
                "precision": round(cp, 3),
                "recall": round(cr, 3),
                "f1": round(cf1, 3),
            }

        summary[det_name] = {
            "pages": len(fixtures),
            "tp": tot_tp,
            "fp": tot_fp,
            "fn": tot_fn,
            "precision": round(prec, 3),
            "recall": round(rec, 3),
            "f1": round(f1, 3),
            "mean_matched_iou": round(float(np.mean(all_ious)) if all_ious else 0.0, 3),
            "median_cpu_ms_per_page": round(float(np.median(latencies_ms)), 1),
            "by_category": cat_out,
        }

    # Visual comparison grid across the 4 tricky categories (2x preview subsample keeps figure render <1s)
    fig, axes = plt.subplots(len(visual_samples), 3, figsize=(13, 14), dpi=115)
    fig.patch.set_facecolor("#FBF7F2")
    cols = [("InkCurl Baseline (BubbleZoom.kt)", "inkcurl_baseline", "#D93A1E"),
            ("V1: Gap-Bridge Pre-Close", "v1_gap_bridge", "#0F62FE"),
            ("V2: Dual-Polarity + Tinted", "v2_dual_polarity", "#198038")]
    for r, (cat, img, gts, det_map) in enumerate(visual_samples):
        thumb = img[::2, ::2]
        for c, (label, key, color) in enumerate(cols):
            ax = axes[r, c]
            ax.imshow(thumb)
            for gx0, gy0, gx1, gy1 in gts:
                ax.add_patch(patches.Rectangle((gx0 * 0.5, gy0 * 0.5), (gx1 - gx0) * 0.5, (gy1 - gy0) * 0.5, fill=False, edgecolor="#100F12", linewidth=1.6, linestyle="--"))
            for px0, py0, px1, py1 in det_map.get(key, []):
                ax.add_patch(patches.Rectangle((px0 * 0.5, py0 * 0.5), (px1 - px0) * 0.5, (py1 - py0) * 0.5, fill=False, edgecolor=color, linewidth=2.5))
            if r == 0:
                ax.set_title(label, fontsize=10, fontweight="bold", color="#100F12")
            ax.set_ylabel(cat, fontsize=9, color="#100F12")
            ax.set_xticks([])
            ax.set_yticks([])

    fig.suptitle("Bubble Zoom Detection: Ground Truth (dashed black) vs Baseline & Candidates", fontsize=12, fontweight="bold", color="#100F12")
    plt.tight_layout()
    fig.savefig(out_dir / "bubble_zoom_comparison.png", dpi=115)
    plt.close(fig)

    return summary


def _eval_panel_order(preds: list[tuple[int, int, int, int]], gts: list[tuple[int, int, int, int]]) -> dict[str, Any]:
    """Match predicted panels to GT panels via IoU >= 0.5 and compute recall + Kendall/exact order accuracy."""
    matched_gt_indices: list[int] = []
    used = set()
    ious: list[float] = []
    for p in preds:
        best_j = -1
        best_iou = 0.0
        for j, g in enumerate(gts):
            if j in used:
                continue
            iou = _box_iou(p, g)
            if iou >= 0.50 and iou > best_iou:
                best_iou = iou
                best_j = j
        if best_j >= 0:
            used.add(best_j)
            matched_gt_indices.append(best_j)
            ious.append(best_iou)

    panel_recall = len(used) / float(max(1, len(gts)))
    exact_order = matched_gt_indices == list(range(len(gts)))
    # Pairwise order concordance among matched panels
    concordant = 0
    total_pairs = 0
    for i in range(len(matched_gt_indices)):
        for j in range(i + 1, len(matched_gt_indices)):
            total_pairs += 1
            if matched_gt_indices[i] < matched_gt_indices[j]:
                concordant += 1
    pairwise_acc = (concordant / float(total_pairs)) if total_pairs > 0 else (1.0 if len(gts) <= 1 and len(used) == len(gts) else 0.0)
    return {
        "gt_count": len(gts),
        "pred_count": len(preds),
        "matched": len(used),
        "panel_recall": round(panel_recall, 3),
        "exact_order_match": exact_order,
        "pairwise_order_acc": round(pairwise_acc, 3),
        "matched_sequence": matched_gt_indices,
    }


def run_panel_order_suite(out_dir: Path) -> dict[str, Any]:
    fixtures = build_panel_fixtures()
    algos = {
        "panelzoom_baseline": detect_panels_baseline,
        "v1_polarity_dag": detect_panels_v1_polarity_dag,
    }

    summary: dict[str, Any] = {}
    plot_pages: list[tuple[Any, list[tuple[int, int, int, int]], list[tuple[int, int, int, int]]]] = []

    for name, fn in algos.items():
        per_page = []
        lat_ms = []
        for idx, page in enumerate(fixtures):
            t0 = time.perf_counter()
            preds = fn(page.image, page.right_to_left)
            lat_ms.append((time.perf_counter() - t0) * 1000.0)
            ev = _eval_panel_order(preds, page.gt_boxes)
            ev["page_id"] = page.page_id
            ev["layout_type"] = page.layout_type
            ev["rtl"] = page.right_to_left
            per_page.append(ev)
            if name == "panelzoom_baseline":
                plot_pages.append((page, preds, []))
            else:
                plot_pages[idx] = (plot_pages[idx][0], plot_pages[idx][1], preds)

        summary[name] = {
            "pages": len(fixtures),
            "mean_panel_recall": round(float(np.mean([p["panel_recall"] for p in per_page])), 3),
            "exact_sequence_pages": sum(1 for p in per_page if p["exact_order_match"]),
            "mean_pairwise_order_acc": round(float(np.mean([p["pairwise_order_acc"] for p in per_page])), 3),
            "median_cpu_ms_per_page": round(float(np.median(lat_ms)), 1),
            "per_page": per_page,
        }

    # Visualize 3 tricky cases: staggered_rtl, black_gutter_rtl, diagonal_rtl
    chosen = [p for p in plot_pages if p[0].page_id in {"panel_staggered_rtl", "panel_black_gutter_rtl", "panel_diagonal_rtl"}]
    fig, axes = plt.subplots(len(chosen), 2, figsize=(10, 12), dpi=115)
    fig.patch.set_facecolor("#FBF7F2")
    for r, (page, base_preds, v1_preds) in enumerate(chosen):
        thumb = page.image[::2, ::2]
        for c, (title, preds, col) in enumerate([
            ("PanelZoom.kt Baseline", base_preds, "#D93A1E"),
            ("V1: Polarity-Aware + Component DAG", v1_preds, "#198038"),
        ]):
            ax = axes[r, c]
            ax.imshow(thumb)
            for k, (x0, y0, x1, y1) in enumerate(preds, start=1):
                ax.add_patch(patches.Rectangle((x0 * 0.5, y0 * 0.5), (x1 - x0) * 0.5, (y1 - y0) * 0.5, fill=False, edgecolor=col, linewidth=2.5))
                ax.text(x0 * 0.5 + 9, y0 * 0.5 + 23, f"#{k}", color="#FBF7F2", fontsize=11, fontweight="bold",
                        bbox=dict(boxstyle="round,pad=0.25", facecolor=col, edgecolor="none"))
            if r == 0:
                ax.set_title(title, fontsize=10, fontweight="bold", color="#100F12")
            ax.set_ylabel(f"{page.layout_type}\n({'RTL' if page.right_to_left else 'LTR'})", fontsize=9, color="#100F12")
            ax.set_xticks([])
            ax.set_yticks([])

    fig.suptitle("Panel Detection & Reading Order (#1, #2, ...) on Staggered / Black-Gutter / Diagonal Pages", fontsize=11, fontweight="bold", color="#100F12")
    plt.tight_layout()
    fig.savefig(out_dir / "panel_order_comparison.png", dpi=115)
    plt.close(fig)

    return summary


def run_audio_scene_suite(out_dir: Path) -> dict[str, Any]:
    dataset, chapter_seq = build_audio_scene_fixtures()
    mood_idx = {m: i for i, m in enumerate(AUDIO_MOODS)}
    conf = np.zeros((len(AUDIO_MOODS), len(AUDIO_MOODS)), dtype=int)
    lat_ms = []
    correct = 0

    for sample in dataset:
        t0 = time.perf_counter()
        pred, _ = classify_audio_scene(sample.image)
        lat_ms.append((time.perf_counter() - t0) * 1000.0)
        conf[mood_idx[sample.mood], mood_idx[pred]] += 1
        if pred == sample.mood:
            correct += 1

    # Simulate 15-page chapter progression comparing raw predictions vs 2-page hysteresis
    hyst = ChapterAudioHysteresis(dwell_pages=2, initial_mood=chapter_seq[0].mood)
    gt_seq = [s.mood for s in chapter_seq]
    raw_seq = [classify_audio_scene(s.image)[0] for s in chapter_seq]
    hyst_seq = [hyst.step(r) for r in raw_seq]

    raw_switches = sum(1 for a, b in zip(raw_seq, raw_seq[1:]) if a != b)
    hyst_switches = sum(1 for a, b in zip(hyst_seq, hyst_seq[1:]) if a != b)

    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(13, 5.2), dpi=130)
    fig.patch.set_facecolor("#FBF7F2")
    im = ax1.imshow(conf, cmap="YlOrRd")
    ax1.set_xticks(range(len(AUDIO_MOODS)))
    ax1.set_yticks(range(len(AUDIO_MOODS)))
    short_names = ["Rain", "City", "Battle", "Quiet", "Horror"]
    ax1.set_xticklabels(short_names, rotation=25, fontsize=9)
    ax1.set_yticklabels(short_names, fontsize=9)
    ax1.set_xlabel("Predicted Mood", fontsize=9)
    ax1.set_ylabel("Ground Truth Mood", fontsize=9)
    ax1.set_title(f"5-Mood Classifier ({correct}/{len(dataset)} = {100.0 * correct / len(dataset):.1f}%)", fontsize=10, fontweight="bold")
    for i in range(len(AUDIO_MOODS)):
        for j in range(len(AUDIO_MOODS)):
            ax1.text(j, i, str(conf[i, j]), ha="center", va="center", color="#100F12", fontweight="bold")

    xs = list(range(len(chapter_seq)))
    ax2.step(xs, [mood_idx[m] for m in gt_seq], where="mid", label="True Scene", linestyle="--", color="#100F12", linewidth=1.8)
    ax2.step(xs, [mood_idx[m] for m in raw_seq], where="mid", label=f"Raw Frame ({raw_switches} switches)", color="#D93A1E", alpha=0.7, linewidth=1.5)
    ax2.step(xs, [mood_idx[m] for m in hyst_seq], where="mid", label=f"2-Page Hysteresis ({hyst_switches} switches)", color="#198038", linewidth=2.5)
    ax2.set_yticks(range(len(AUDIO_MOODS)))
    ax2.set_yticklabels(short_names, fontsize=9)
    ax2.set_xlabel("Chapter Page Index", fontsize=9)
    ax2.set_title("15-Page Chapter Track Stability (Suppresses 1-Page Outliers)", fontsize=10, fontweight="bold")
    ax2.legend(loc="upper left", fontsize=8)
    ax2.grid(alpha=0.25)

    plt.tight_layout()
    fig.savefig(out_dir / "audio_scene_summary.png", dpi=130)
    plt.close(fig)

    return {
        "dataset_pages": len(dataset),
        "accuracy": round(correct / float(len(dataset)), 3),
        "median_cpu_ms_per_page": round(float(np.median(lat_ms)), 2),
        "model_weights_bytes": 0,
        "chapter_raw_switches": raw_switches,
        "chapter_hysteresis_switches": hyst_switches,
        "confusion_matrix": conf.tolist(),
    }


def main() -> None:
    out_dir = Path(__file__).resolve().parent / "outputs"
    out_dir.mkdir(parents=True, exist_ok=True)
    t0 = time.perf_counter()

    env_info = {
        "runtime": "local_cpu_sandbox_not_android_device",
        "python": platform.python_version(),
        "os": platform.platform(),
        "cpu_count": os.cpu_count(),
        "numpy": np.__version__,
        "pillow": PIL.__version__,
        "matplotlib": matplotlib.__version__,
    }

    enh = run_enhancement_suite(out_dir)
    bz = run_bubble_zoom_suite(out_dir)
    pz = run_panel_order_suite(out_dir)
    aud = run_audio_scene_suite(out_dir)

    peak_rss_mib = round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0, 2)

    report = {
        "disclaimer": (
            "Executed on synthetic fixtures in headless Linux CPU Python sandbox. "
            "Timings do NOT establish physical Razr Fold or 6 GB TCL tablet latency."
        ),
        "environment": env_info,
        "elapsed_total_s": round(time.perf_counter() - t0, 2),
        "process_peak_rss_mib": peak_rss_mib,
        "enhancement_and_janai": enh,
        "bubble_zoom": bz,
        "panel_order": pz,
        "audio_scene": aud,
    }

    (out_dir / "benchmark_results_local_cpu.json").write_text(json.dumps(report, indent=2))
    print(json.dumps({
        "elapsed_s": report["elapsed_total_s"],
        "bubble_zoom_f1": {k: v["f1"] for k, v in bz.items()},
        "panel_exact_pages": {k: f"{v['exact_sequence_pages']}/{v['pages']}" for k, v in pz.items()},
        "audio_acc": aud["accuracy"],
        "audio_switches": f"{aud['chapter_raw_switches']} -> {aud['chapter_hysteresis_switches']}",
    }, indent=2))


if __name__ == "__main__":
    main()
