# JaNai ONNX FP16 benchmark + hash check. Run in Colab (GPU runtime): paste into a cell, or `python janai_benchmark.py`.
# Models are official releases (no export needed): sizes/hashes match JaNaiModelCatalog.kt.
import subprocess, sys, hashlib, time, os, glob
subprocess.run([sys.executable, "-m", "pip", "-q", "install", "onnxruntime-gpu", "py7zr", "numpy", "pillow", "requests"], check=True)
import requests, py7zr, numpy as np, onnxruntime as ort

BASE = "https://github.com/the-database/MangaJaNai/releases/download"
PACKS = {
    "bw":    (f"{BASE}/1.0.0/MangaJaNai_V1_ONNX_fp16.7z", "2c3809d712e3e96d107e2a59802186c284fac49d91a211435c8c896432ba27ab"),
    "color": (f"{BASE}/3.0.0/IllustrationJaNai_V3_ONNX_fp16.7z", "bd7db0632b37b95b06410e99f95347980010b2ccc54730e2d68501f25bae898c"),
}
SIZES = {"bw": (1145, 784), "color": (3057, 1988)}   # H, W pages from the spike
TILES = (256, 512); OVERLAP = 16

for name, (url, sha) in PACKS.items():
    f = f"{name}.7z"
    if not os.path.exists(f):
        open(f, "wb").write(requests.get(url).content)
    got = hashlib.sha256(open(f, "rb").read()).hexdigest()
    if got != sha:
        raise SystemExit(f"{name} SHA256 MISMATCH: got {got}, expected {sha} — refusing to extract an unverified pack")
    print(name, "SHA256 OK")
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
