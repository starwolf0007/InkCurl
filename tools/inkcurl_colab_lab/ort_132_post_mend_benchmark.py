#!/usr/bin/env python3
"""
InkCurl Post-Mend ONNX Runtime 1.32.0 Reproducible Benchmark Harness.

Runs cleanly on both:
  1. Cloud Linux x86_64 CPU (e.g. CI / devbox baseline)
  2. Google Colab GPU runtime (T4 / L4 when CUDAExecutionProvider is present)

IMPORTANT: Cloud x86_64 / T4 timings are baseline algorithmic & ORT-setting
comparisons only. Physical Android performance (Motorola Razr Fold, 6 GB TCL
NXTPAPER tablet, ARM64 XNNPACK/QNN, thermal throttling) MUST be measured on Android.

Usage:
  /tmp/colab_venv/bin/python tools/inkcurl_colab_lab/ort_132_post_mend_benchmark.py \
      --output tools/inkcurl_colab_lab/ort_132_baseline_linux_cpu.json
"""

from __future__ import annotations

import argparse
import gc
import io
import json
import os
import platform
import resource
import statistics
import struct
import sys
import tempfile
import time
from pathlib import Path
from typing import Any

import numpy as np
import onnxruntime as ort
from PIL import Image


# ---------------------------------------------------------------------------
# Minimal dependency-free ONNX protobuf encoder (IR v8, opset 17)
# ---------------------------------------------------------------------------

def _varint(value: int) -> bytes:
    if value < 0:
        value &= (1 << 64) - 1
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            break
    return bytes(out)


def _tag(field: int, wire_type: int) -> bytes:
    return _varint((field << 3) | wire_type)


def _f_varint(field: int, value: int) -> bytes:
    return _tag(field, 0) + _varint(value)


def _f_bytes(field: int, payload: bytes) -> bytes:
    return _tag(field, 2) + _varint(len(payload)) + payload


def _f_str(field: int, value: str) -> bytes:
    return _f_bytes(field, value.encode("utf-8"))


def _tensor_proto(name: str, array: np.ndarray) -> bytes:
    # ONNX TensorProto data_type: FLOAT=1, FLOAT16=10
    if array.dtype == np.float32:
        dt = 1
    elif array.dtype == np.float16:
        dt = 10
    else:
        raise ValueError(f"Unsupported dtype: {array.dtype}")
    buf = bytearray()
    for dim in array.shape:
        buf.extend(_f_varint(1, int(dim)))      # dims
    buf.extend(_f_varint(2, dt))                # data_type
    buf.extend(_f_str(8, name))                 # name
    buf.extend(_f_bytes(9, np.ascontiguousarray(array).tobytes()))  # raw_data
    return bytes(buf)


def _attr_ints(name: str, ints: list[int]) -> bytes:
    # AttributeProto: name=1, type=4 (INTS=7), ints=8 (repeated int64)
    buf = bytearray()
    buf.extend(_f_str(1, name))
    for v in ints:
        buf.extend(_f_varint(8, v))
    buf.extend(_f_varint(20, 7))                # AttributeType.INTS = 7
    return bytes(buf)


def _attr_str(name: str, val: str) -> bytes:
    # AttributeProto: name=1, s=4, type=20 (STRING=3)
    buf = bytearray()
    buf.extend(_f_str(1, name))
    buf.extend(_f_bytes(4, val.encode("utf-8")))
    buf.extend(_f_varint(20, 3))                # AttributeType.STRING = 3
    return bytes(buf)


def _attr_int(name: str, val: int) -> bytes:
    # AttributeProto: name=1, i=3, type=20 (INT=2)
    buf = bytearray()
    buf.extend(_f_str(1, name))
    buf.extend(_f_varint(3, val))
    buf.extend(_f_varint(20, 2))                # AttributeType.INT = 2
    return bytes(buf)


def _node_proto(op_type: str, inputs: list[str], outputs: list[str], name: str, attrs: list[bytes] | None = None) -> bytes:
    buf = bytearray()
    for i in inputs:
        buf.extend(_f_str(1, i))
    for o in outputs:
        buf.extend(_f_str(2, o))
    buf.extend(_f_str(3, name))
    buf.extend(_f_str(4, op_type))
    if attrs:
        for a in attrs:
            buf.extend(_f_bytes(5, a))
    return bytes(buf)


def _value_info_image(name: str, elem_type: int, batch: int = 1, channels: int = 3, h_param: str = "H", w_param: str = "W") -> bytes:
    # TensorShapeProto.Dimension: dim_value=1 or dim_param=2
    dims = [
        _f_varint(1, batch),
        _f_varint(1, channels),
        _f_str(2, h_param),
        _f_str(2, w_param),
    ]
    shape = b"".join(_f_bytes(1, d) for d in dims)
    tensor_type = _f_varint(1, elem_type) + _f_bytes(2, shape)  # TypeProto.Tensor
    type_proto = _f_bytes(1, tensor_type)                        # TypeProto.tensor_type
    return _f_str(1, name) + _f_bytes(2, type_proto)             # ValueInfoProto


def build_synthetic_2x_sr_onnx(
    output_path: Path,
    precision: str = "fp16",
    num_hidden_layers: int = 8,
    channels: int = 24,
    seed: int = 42,
) -> Path:
    """
    Create a deterministic 2x Super-Resolution ONNX model (Conv+Relu blocks -> DepthToSpace(2, CRD)).
    Shape: [1, 3, H, W] -> [1, 3, H_out, W_out].
    """
    rng = np.random.default_rng(seed)
    np_dt = np.float16 if precision == "fp16" else np.float32
    elem_type = 10 if precision == "fp16" else 1

    initializers: list[bytes] = []
    nodes: list[bytes] = []

    def add_conv(in_name: str, out_name: str, layer_idx: int, in_c: int, out_c: int) -> None:
        w = (rng.standard_normal((out_c, in_c, 3, 3)) * np.sqrt(2.0 / (in_c * 9))).astype(np_dt)
        b = np.zeros((out_c,), dtype=np_dt)
        w_name = f"conv{layer_idx}_w"
        b_name = f"conv{layer_idx}_b"
        initializers.append(_tensor_proto(w_name, w))
        initializers.append(_tensor_proto(b_name, b))
        nodes.append(
            _node_proto(
                op_type="Conv",
                inputs=[in_name, w_name, b_name],
                outputs=[out_name],
                name=f"Conv_{layer_idx}",
                attrs=[
                    _attr_ints("kernel_shape", [3, 3]),
                    _attr_ints("pads", [1, 1, 1, 1]),
                    _attr_ints("strides", [1, 1]),
                ],
            )
        )

    cur = "input"
    in_c = 3
    for i in range(num_hidden_layers):
        conv_out = f"h_{i}_conv"
        relu_out = f"h_{i}_relu"
        add_conv(cur, conv_out, i, in_c, channels)
        nodes.append(_node_proto("Relu", [conv_out], [relu_out], f"Relu_{i}"))
        cur = relu_out
        in_c = channels

    # Final conv projects to 3 * 4 = 12 channels for 2x PixelShuffle (DepthToSpace)
    final_conv_out = "subpixel_pre"
    add_conv(cur, final_conv_out, num_hidden_layers, in_c, 12)
    nodes.append(
        _node_proto(
            op_type="DepthToSpace",
            inputs=[final_conv_out],
            outputs=["output"],
            name="PixelShuffle2x",
            attrs=[
                _attr_int("blocksize", 2),
                _attr_str("mode", "CRD"),
            ],
        )
    )

    graph = bytearray()
    for n in nodes:
        graph.extend(_f_bytes(1, n))
    graph.extend(_f_str(2, f"synthetic_janai_2x_{precision}"))
    for init in initializers:
        graph.extend(_f_bytes(5, init))
    graph.extend(_f_bytes(11, _value_info_image("input", elem_type, 1, 3, "H", "W")))
    graph.extend(_f_bytes(12, _value_info_image("output", elem_type, 1, 3, "H_out", "W_out")))

    # ModelProto: ir_version=8, opset_import=[("", 17)], graph=...
    opset = _f_str(1, "") + _f_varint(2, 17)
    model = bytearray()
    model.extend(_f_varint(1, 8))                 # ir_version = 8
    model.extend(_f_bytes(8, opset))            # opset_import
    model.extend(_f_str(2, "inkcurl_benchmark"))
    model.extend(_f_bytes(7, bytes(graph)))

    output_path.write_bytes(bytes(model))
    return output_path


def _rss_mb() -> float:
    # ru_maxrss on Linux is in KiB
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0


def _stats_ms(samples_ns: list[int]) -> dict[str, float]:
    ms = [s / 1_000_000.0 for s in samples_ns]
    ms_sorted = sorted(ms)
    p95_idx = min(len(ms_sorted) - 1, int(0.95 * (len(ms_sorted) - 1)))
    return {
        "median_ms": round(statistics.median(ms), 3),
        "min_ms": round(min(ms), 3),
        "p95_ms": round(ms_sorted[p95_idx], 3),
        "mean_ms": round(statistics.mean(ms), 3),
    }


def benchmark_session_init(model_path: Path, opt_path: Path, iters: int = 5) -> dict[str, Any]:
    # Generate pre-optimized model file once
    so_save = ort.SessionOptions()
    so_save.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    so_save.optimized_model_filepath = str(opt_path)
    so_save.intra_op_num_threads = 2
    so_save.inter_op_num_threads = 1
    _ = ort.InferenceSession(str(model_path), sess_options=so_save, providers=["CPUExecutionProvider"])

    cold_ns: list[int] = []
    for _ in range(iters):
        so = ort.SessionOptions()
        so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        so.intra_op_num_threads = 2
        so.inter_op_num_threads = 1
        t0 = time.perf_counter_ns()
        s = ort.InferenceSession(str(model_path), sess_options=so, providers=["CPUExecutionProvider"])
        cold_ns.append(time.perf_counter_ns() - t0)
        del s

    warm_ns: list[int] = []
    for _ in range(iters):
        so = ort.SessionOptions()
        so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_DISABLE_ALL
        so.intra_op_num_threads = 2
        so.inter_op_num_threads = 1
        t0 = time.perf_counter_ns()
        s = ort.InferenceSession(str(opt_path), sess_options=so, providers=["CPUExecutionProvider"])
        warm_ns.append(time.perf_counter_ns() - t0)
        del s

    return {
        "model_size_kb": round(model_path.stat().st_size / 1024.0, 2),
        "optimized_model_size_kb": round(opt_path.stat().st_size / 1024.0, 2),
        "cold_ort_enable_all": _stats_ms(cold_ns),
        "preoptimized_ort_disable_all": _stats_ms(warm_ns),
    }


def benchmark_threads_and_spinning(model_path: Path, dtype: np.dtype, tile_px: int = 256, runs: int = 5) -> list[dict[str, Any]]:
    x = np.random.default_rng(7).random((1, 3, tile_px, tile_px), dtype=np.float32).astype(dtype)
    results = []
    for threads in (1, 2, 4):
        for spinning in ("0", "1"):
            so = ort.SessionOptions()
            so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
            so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
            so.intra_op_num_threads = threads
            so.inter_op_num_threads = 1
            so.add_session_config_entry("session.intra_op.allow_spinning", spinning)
            so.add_session_config_entry("session.inter_op.allow_spinning", "0")
            sess = ort.InferenceSession(str(model_path), sess_options=so, providers=["CPUExecutionProvider"])
            inp_name = sess.get_inputs()[0].name
            # Warmup
            sess.run(None, {inp_name: x})
            times_ns = []
            for _ in range(runs):
                t0 = time.perf_counter_ns()
                out = sess.run(None, {inp_name: x})
                times_ns.append(time.perf_counter_ns() - t0)
                assert out[0].shape == (1, 3, tile_px * 2, tile_px * 2)
            results.append(
                {
                    "dtype": str(dtype),
                    "tile_px": tile_px,
                    "intra_op_threads": threads,
                    "allow_spinning": spinning == "1",
                    **_stats_ms(times_ns),
                }
            )
            del sess
    return results


def benchmark_mem_pattern_tile_shapes(model_path: Path, dtype: np.dtype) -> dict[str, Any]:
    rng = np.random.default_rng(11)
    tile_uniform = rng.random((1, 3, 256, 256), dtype=np.float32).astype(dtype)
    tile_edge_1 = rng.random((1, 3, 256, 192), dtype=np.float32).astype(dtype)
    tile_edge_2 = rng.random((1, 3, 144, 256), dtype=np.float32).astype(dtype)
    tile_edge_3 = rng.random((1, 3, 144, 192), dtype=np.float32).astype(dtype)
    variable_sequence = [
        tile_uniform, tile_uniform, tile_edge_1,
        tile_uniform, tile_uniform, tile_edge_1,
        tile_edge_2, tile_edge_2, tile_edge_3,
    ]
    fixed_sequence = [tile_uniform] * len(variable_sequence)

    out = {}
    for label, seq, mem_pattern, cpu_arena in [
        ("variable_edge_mem_pattern_on", variable_sequence, True, True),
        ("variable_edge_mem_pattern_off", variable_sequence, False, True),
        ("uniform_256_padded_mem_pattern_on", fixed_sequence, True, True),
        ("uniform_256_cpu_arena_off", fixed_sequence, True, False),
    ]:
        so = ort.SessionOptions()
        so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        so.intra_op_num_threads = 2
        so.inter_op_num_threads = 1
        so.enable_mem_pattern = mem_pattern
        so.enable_cpu_mem_arena = cpu_arena
        so.add_session_config_entry("session.intra_op.allow_spinning", "0")
        sess = ort.InferenceSession(str(model_path), sess_options=so, providers=["CPUExecutionProvider"])
        inp = sess.get_inputs()[0].name
        for t in seq:
            sess.run(None, {inp: t})
        page_times_ns = []
        for _ in range(3):
            t0 = time.perf_counter_ns()
            for t in seq:
                sess.run(None, {inp: t})
            page_times_ns.append(time.perf_counter_ns() - t0)
        out[label] = {
            "tile_count": len(seq),
            "enable_mem_pattern": mem_pattern,
            "enable_cpu_mem_arena": cpu_arena,
            **_stats_ms(page_times_ns),
        }
        del sess
    return out


def benchmark_fp16_lut_simulation(src_w: int = 900, src_h: int = 1350) -> dict[str, Any]:
    """
    Compare naive per-element float->fp16 / fp16->u8 math vs 256-entry / 65536-entry LUTs
    using NumPy indexing on a full 2x upscaled page (src 900x1350 -> out 1800x2700 = 4.86 MP).
    Note: JVM speedup is larger relative to NumPy C loops because Fp16Conversions + division
    runs scalar per channel inside JaNaiPageUpscaler.fillTileFloat16 / stitchTileOutput.
    """
    rng = np.random.default_rng(19)
    src_u8 = rng.integers(0, 256, size=(src_h * src_w * 3,), dtype=np.uint8)
    out_fp16_bits = rng.integers(0, 65536, size=(src_h * 2 * src_w * 2 * 3,), dtype=np.uint16)

    byte_to_fp16 = (np.arange(256, dtype=np.float32) / 255.0).astype(np.float16).view(np.uint16)
    fp16_vals = np.arange(65536, dtype=np.uint16).view(np.float16).astype(np.float32)
    fp16_to_u8 = np.clip(np.where(np.isnan(fp16_vals), 0.0, fp16_vals) * 255.0 + 0.5, 0.0, 255.0).astype(np.uint8)

    # Verify edge semantics matching JaNaiPageUpscaler.floatToColorByte
    assert fp16_to_u8[0x7E00] == 0   # NaN -> 0
    assert fp16_to_u8[0x7C00] == 255 # +Inf -> 255
    assert fp16_to_u8[0xFC00] == 0   # -Inf -> 0

    enc_direct_ns, enc_lut_ns, dec_direct_ns, dec_lut_ns = [], [], [], []
    for _ in range(5):
        t0 = time.perf_counter_ns()
        _ = (src_u8.astype(np.float32) / 255.0).astype(np.float16).view(np.uint16)
        enc_direct_ns.append(time.perf_counter_ns() - t0)

        t0 = time.perf_counter_ns()
        _ = byte_to_fp16[src_u8]
        enc_lut_ns.append(time.perf_counter_ns() - t0)

        t0 = time.perf_counter_ns()
        f = out_fp16_bits.view(np.float16).astype(np.float32)
        _ = np.clip(np.where(np.isnan(f), 0.0, f) * 255.0 + 0.5, 0.0, 255.0).astype(np.uint8)
        dec_direct_ns.append(time.perf_counter_ns() - t0)

        t0 = time.perf_counter_ns()
        _ = fp16_to_u8[out_fp16_bits]
        dec_lut_ns.append(time.perf_counter_ns() - t0)

    return {
        "source_resolution": f"{src_w}x{src_h}",
        "output_resolution": f"{src_w * 2}x{src_h * 2}",
        "encode_direct_numpy": _stats_ms(enc_direct_ns),
        "encode_lut_numpy": _stats_ms(enc_lut_ns),
        "decode_direct_numpy": _stats_ms(dec_direct_ns),
        "decode_lut_numpy": _stats_ms(dec_lut_ns),
    }


def benchmark_png_vs_rgba_roundtrip(widths_heights: list[tuple[int, int]]) -> list[dict[str, Any]]:
    results = []
    for w, h in widths_heights:
        # Realistic synthetic manga/comic page: warm paper ground, inked panel borders,
        # halftone screentone band, and soft shaded speech/art gradient (compressible like real pages)
        y_idx = np.arange(h, dtype=np.uint16)[:, None]
        x_idx = np.arange(w, dtype=np.uint16)[None, :]
        canvas = np.full((h, w, 3), 248, dtype=np.uint8)
        # Shaded background band + halftone pattern
        tone = ((x_idx // 4 + y_idx // 4) % 2 == 0) & (y_idx > h // 4) & (y_idx < h // 2)
        canvas[tone] = 190
        # Inked panel rectangles + gutter borders
        border = (x_idx < 32) | (x_idx > w - 32) | (y_idx < 32) | (y_idx > h - 32) | (
            (np.abs(y_idx.astype(np.int32) - h // 2) < 8)
        )
        canvas[border] = 18
        img = Image.fromarray(canvas, mode="RGB")

        png_enc_ns, png_dec_ns, webp_enc_ns, webp_dec_ns = [], [], [], []
        png_bytes_len = 0
        webp_bytes_len = 0

        for _ in range(2):
            buf = io.BytesIO()
            t0 = time.perf_counter_ns()
            img.save(buf, format="PNG", compress_level=6)
            png_enc_ns.append(time.perf_counter_ns() - t0)
            raw = buf.getvalue()
            png_bytes_len = len(raw)

            t0 = time.perf_counter_ns()
            with Image.open(io.BytesIO(raw)) as dec:
                dec.load()
            png_dec_ns.append(time.perf_counter_ns() - t0)

            wbuf = io.BytesIO()
            t0 = time.perf_counter_ns()
            img.save(wbuf, format="WEBP", lossless=True, method=1)
            webp_enc_ns.append(time.perf_counter_ns() - t0)
            wraw = wbuf.getvalue()
            webp_bytes_len = len(wraw)

            t0 = time.perf_counter_ns()
            with Image.open(io.BytesIO(wraw)) as dec:
                dec.load()
            webp_dec_ns.append(time.perf_counter_ns() - t0)

        png_roundtrip = _stats_ms([e + d for e, d in zip(png_enc_ns, png_dec_ns)])
        webp_roundtrip = _stats_ms([e + d for e, d in zip(webp_enc_ns, webp_dec_ns)])
        results.append(
            {
                "resolution": f"{w}x{h}",
                "megapixels": round((w * h) / 1_000_000.0, 2),
                "png_size_mb": round(png_bytes_len / (1024 * 1024), 2),
                "png_encode": _stats_ms(png_enc_ns),
                "png_decode": _stats_ms(png_dec_ns),
                "png_roundtrip_total": png_roundtrip,
                "webp_lossless_fast_size_mb": round(webp_bytes_len / (1024 * 1024), 2),
                "webp_lossless_roundtrip_total": webp_roundtrip,
            }
        )
    return results


def maybe_benchmark_cuda(model_path: Path, tile_px: int = 256) -> dict[str, Any] | None:
    if "CUDAExecutionProvider" not in ort.get_available_providers():
        return None
    x = np.random.default_rng(7).random((1, 3, tile_px, tile_px), dtype=np.float32).astype(np.float16)
    so = ort.SessionOptions()
    so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    sess = ort.InferenceSession(str(model_path), sess_options=so, providers=["CUDAExecutionProvider", "CPUExecutionProvider"])
    inp = sess.get_inputs()[0].name
    sess.run(None, {inp: x})
    times_ns = []
    for _ in range(20):
        t0 = time.perf_counter_ns()
        sess.run(None, {inp: x})
        times_ns.append(time.perf_counter_ns() - t0)
    return {"provider": "CUDAExecutionProvider", "tile_px": tile_px, **_stats_ms(times_ns)}


def main() -> int:
    parser = argparse.ArgumentParser(description="InkCurl Post-Mend ORT 1.32.0 Reproducible Benchmark")
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("tools/inkcurl_colab_lab/ort_132_baseline_linux_cpu.json"),
        help="Path to write JSON benchmark results",
    )
    args = parser.parse_args()

    ort.set_default_logger_severity(3)
    rss_start = _rss_mb()

    with tempfile.TemporaryDirectory(prefix="inkcurl_ort132_") as tmpdir:
        tmp = Path(tmpdir)
        init_model = build_synthetic_2x_sr_onnx(tmp / "sr_2x_init_10l_fp16.onnx", precision="fp16", num_hidden_layers=10, channels=24)
        fp16_tile_model = build_synthetic_2x_sr_onnx(tmp / "sr_2x_tile_3l_fp16.onnx", precision="fp16", num_hidden_layers=3, channels=12)
        fp32_tile_model = build_synthetic_2x_sr_onnx(tmp / "sr_2x_tile_3l_fp32.onnx", precision="fp32", num_hidden_layers=3, channels=12)
        fp16_opt = tmp / "sr_2x_init_10l_fp16.opt.onnx"

        init_res = benchmark_session_init(init_model, fp16_opt, iters=5)
        threads_fp16 = benchmark_threads_and_spinning(fp16_tile_model, np.float16, tile_px=256, runs=5)
        threads_fp32 = benchmark_threads_and_spinning(fp32_tile_model, np.float32, tile_px=256, runs=5)
        mem_pattern_res = benchmark_mem_pattern_tile_shapes(fp32_tile_model, np.float32)
        fp16_lut_res = benchmark_fp16_lut_simulation(900, 1350)
        png_roundtrip_res = benchmark_png_vs_rgba_roundtrip([(1800, 2700), (2000, 3000)])
        cuda_res = maybe_benchmark_cuda(init_model, tile_px=256)

    gc.collect()
    rss_end = _rss_mb()

    payload = {
        "schema_version": 1,
        "generated_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "platform_warning": "Cloud Linux x86_64 CPU baseline — NOT Android ARM64 / Razr Fold / TCL 6 GB device measurements",
        "environment": {
            "python": sys.version.split()[0],
            "onnxruntime": ort.__version__,
            "numpy": np.__version__,
            "pillow": Image.__version__,
            "available_providers": ort.get_available_providers(),
            "platform": platform.platform(),
            "machine": platform.machine(),
            "cpu_count": os.cpu_count(),
            "rss_start_mb": round(rss_start, 2),
            "rss_peak_mb": round(rss_end, 2),
        },
        "benchmarks": {
            "session_init_fp16_synthetic_10layer": init_res,
            "thread_and_spinning_scaling_fp16": threads_fp16,
            "thread_and_spinning_scaling_fp32": threads_fp32,
            "mem_pattern_and_arena_fp32": mem_pattern_res,
            "fp16_lut_page_4_86mp_numpy": fp16_lut_res,
            "png_vs_webp_roundtrip_overhead": png_roundtrip_res,
            "colab_cuda_optional": cuda_res,
        },
    }

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")

    print("=== InkCurl Post-Mend ORT 1.32.0 Reproducible Benchmark ===")
    print("WARNING:", payload["platform_warning"])
    print(f"ORT={ort.__version__} providers={ort.get_available_providers()} cpus={os.cpu_count()} peak_rss={rss_end:.1f} MB")
    print(f"Session init: cold={init_res['cold_ort_enable_all']['median_ms']} ms vs preoptimized={init_res['preoptimized_ort_disable_all']['median_ms']} ms")
    print("Thread scaling (FP32 256x256 synthetic):")
    for r in threads_fp32:
        print(f"  threads={r['intra_op_threads']} spin={r['allow_spinning']} -> median={r['median_ms']} ms")
    print("Thread scaling (FP16 256x256 synthetic on x86 CPU):")
    for r in threads_fp16:
        print(f"  threads={r['intra_op_threads']} spin={r['allow_spinning']} -> median={r['median_ms']} ms")
    for k, v in mem_pattern_res.items():
        print(f"Mem pattern {k}: median={v['median_ms']} ms / 9-tile page")
    print(f"FP16 LUT 4.86MP (NumPy): enc {fp16_lut_res['encode_direct_numpy']['median_ms']}ms -> {fp16_lut_res['encode_lut_numpy']['median_ms']}ms; dec {fp16_lut_res['decode_direct_numpy']['median_ms']}ms -> {fp16_lut_res['decode_lut_numpy']['median_ms']}ms")
    for r in png_roundtrip_res:
        print(f"Roundtrip {r['resolution']} ({r['megapixels']} MP): PNG encode+decode={r['png_roundtrip_total']['median_ms']} ms ({r['png_size_mb']} MB), WebP lossless={r['webp_lossless_roundtrip_total']['median_ms']} ms ({r['webp_lossless_fast_size_mb']} MB)")
    print(f"Wrote {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
