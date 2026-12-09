# JaNai ONNX FP16 benchmark + hash check. Run in Colab (GPU runtime): paste into a cell, or `python janai_benchmark.py`.
# Models are official releases (no export needed): sizes/hashes match JaNaiModelCatalog.kt.
import subprocess, sys, hashlib, time, os, glob
subprocess.run([sys.executable, "-m", "pip", "-q", "install", "onnxruntime-gpu", "py7zr", "numpy", "pillow", "requests"], check=True)
import requests, py7zr, numpy as np, onnxruntime as ort

BASE = "https://github.com/the-database/MangaJaNai/releases/download"
PACKS = {
    "bw":    (f"{BASE}/1.0.0/MangaJaNai_V1_ONNX_fp16.7z", "2c3809d712e3e96d107e2a59802186c284fac49d91a211435c8c896432ba27ab"),
}
# Color = SPAN_S only (Bryan, Dec 9). App fetches just the ~0.8 MB zip entry via HTTP Range.
SPAN = {
    "color_denoise": (f"{BASE}/3.0.0/IllustrationJaNai_V3denoise_onnx.zip", 7156715, 776000, "cd0344ebae36281206827954b730e0f944ce961dbbe059a41a083014f3e7c03a"),
    "color_detail":  (f"{BASE}/3.0.0/IllustrationJaNai_V3detail_onnx.zip",  7157152, 775895, "00b6a70642914371453bec96fbb7087697651c12ae8b0a3dbde5b9b4d82435b1"),
}
SIZES = {"bw": (1145, 784), "color_denoise": (1145, 784), "color_detail": (1145, 784)}   # H, W pages from the spike
TILES = (256, 512); OVERLAP = 16

import zlib
for name, (url, off, cs, sha) in SPAN.items():
    raw = requests.get(url, headers={"Range": f"bytes={off}-{off+cs-1}"}).content
    model = zlib.decompressobj(-15).decompress(raw)
    print(name, "SHA256", "OK" if hashlib.sha256(model).hexdigest() == sha else "MISMATCH")
    os.makedirs(name, exist_ok=True); open(f"{name}/{name}.onnx", "wb").write(model)

def bench(name, onnx):
    sess = ort.InferenceSession(onnx, providers=["CUDAExecutionProvider", "CPUExecutionProvider"])
    inp = sess.get_inputs()[0]; dt = np.float16 if "float16" in inp.type else np.float32
    H, W = SIZES[name]
    for t in TILES:
        tiles = -(-H // (t - 2 * OVERLAP)) * -(-W // (t - 2 * OVERLAP))
        x = np.random.rand(1, 3, t, t).astype(dt)
        sess.run(None, {inp.name: x})
        s = time.perf_counter(); sess.run(None, {inp.name: x}); per = time.perf_counter() - s
        print(f" {name} {W}x{H} tile={t}: {tiles} tiles, ~{per*1000:.0f} ms/tile, ~{per*tiles:.1f} s/page (T4 estimate)")

for name in SPAN:
    bench(name, f"{name}/{name}.onnx")

for name, (url, sha) in PACKS.items():
    f = f"{name}.7z"
    if not os.path.exists(f):
        open(f, "wb").write(requests.get(url).content)
    got = hashlib.sha256(open(f, "rb").read()).hexdigest()
    print(name, "SHA256", "OK" if got == sha else f"MISMATCH {got}")
    py7zr.SevenZipFile(f).extractall(name)
    for onnx in sorted(glob.glob(f"{name}/**/*.onnx", recursive=True)):
        print(" model", onnx, hashlib.sha256(open(onnx, "rb").read()).hexdigest())
    onnx = sorted(glob.glob(f"{name}/**/*.onnx", recursive=True))[0]
    sess = ort.InferenceSession(onnx, providers=["CUDAExecutionProvider", "CPUExecutionProvider"])
    inp = sess.get_inputs()[0]; dt = np.float16 if "float16" in inp.type else np.float32
    H, W = SIZES[name]
    for t in TILES:
        tiles = -(-H // (t - 2 * OVERLAP)) * -(-W // (t - 2 * OVERLAP))
        x = np.random.rand(1, 3, t, t).astype(dt)
        sess.run(None, {inp.name: x})  # warmup
        s = time.perf_counter(); sess.run(None, {inp.name: x}); per = time.perf_counter() - s
        print(f" {name} {W}x{H} tile={t}: {tiles} tiles, ~{per*1000:.0f} ms/tile, ~{per*tiles:.1f} s/page (T4 estimate)")
