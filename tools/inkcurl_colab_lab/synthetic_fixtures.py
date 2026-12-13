"""Deterministic synthetic benchmark fixtures for InkCurl Colab AI Lab.

Zero copyrighted scans, zero personal reading history, zero user identifiers.
Generates repeatable test pages for:
1. JaNai 2x enhancement + policy cutoff benchmarks (B&W screentones & color halftones).
2. Bubble Zoom detection benchmarks (6 labeled categories + hard negative distractors).
3. Panel detection & RTL/LTR reading order benchmarks (grids, staggered, black gutters, diagonal, bleed).
4. Atmospheric audio scene classification + chapter hysteresis benchmarks (5 moods + sequence).
"""

from __future__ import annotations

import io
import math
import random
from dataclasses import dataclass, field
from typing import Sequence

import numpy as np
from PIL import Image, ImageDraw, ImageFilter


# Crisp 5x7 geometric stroke glyph table so block lettering renders reliably on every OS/Colab runtime
_GLYPH_STROKES: dict[str, list[tuple[tuple[float, float], tuple[float, float]]]] = {
    "A": [((0.0, 1.0), (0.5, 0.0)), ((0.5, 0.0), (1.0, 1.0)), ((0.2, 0.65), (0.8, 0.65))],
    "B": [((0.0, 0.0), (0.0, 1.0)), ((0.0, 0.0), (0.8, 0.0)), ((0.8, 0.0), (0.8, 0.48)), ((0.0, 0.48), (0.85, 0.48)), ((0.85, 0.48), (0.85, 1.0)), ((0.0, 1.0), (0.85, 1.0))],
    "C": [((0.9, 0.12), (0.2, 0.0)), ((0.2, 0.0), (0.0, 0.5)), ((0.0, 0.5), (0.2, 1.0)), ((0.2, 1.0), (0.9, 0.88))],
    "D": [((0.0, 0.0), (0.0, 1.0)), ((0.0, 0.0), (0.7, 0.1)), ((0.7, 0.1), (1.0, 0.5)), ((1.0, 0.5), (0.7, 0.9)), ((0.7, 0.9), (0.0, 1.0))],
    "E": [((0.9, 0.0), (0.0, 0.0)), ((0.0, 0.0), (0.0, 1.0)), ((0.0, 1.0), (0.9, 1.0)), ((0.0, 0.5), (0.7, 0.5))],
    "F": [((0.9, 0.0), (0.0, 0.0)), ((0.0, 0.0), (0.0, 1.0)), ((0.0, 0.5), (0.7, 0.5))],
    "G": [((0.9, 0.15), (0.25, 0.0)), ((0.25, 0.0), (0.0, 0.5)), ((0.0, 0.5), (0.25, 1.0)), ((0.25, 1.0), (0.95, 0.88)), ((0.95, 0.88), (0.95, 0.55)), ((0.55, 0.55), (0.95, 0.55))],
    "H": [((0.0, 0.0), (0.0, 1.0)), ((1.0, 0.0), (1.0, 1.0)), ((0.0, 0.5), (1.0, 0.5))],
    "I": [((0.15, 0.0), (0.85, 0.0)), ((0.5, 0.0), (0.5, 1.0)), ((0.15, 1.0), (0.85, 1.0))],
    "K": [((0.0, 0.0), (0.0, 1.0)), ((0.9, 0.0), (0.0, 0.52)), ((0.15, 0.45), (0.95, 1.0))],
    "L": [((0.0, 0.0), (0.0, 1.0)), ((0.0, 1.0), (0.9, 1.0))],
    "M": [((0.0, 1.0), (0.0, 0.0)), ((0.0, 0.0), (0.5, 0.55)), ((0.5, 0.55), (1.0, 0.0)), ((1.0, 0.0), (1.0, 1.0))],
    "N": [((0.0, 1.0), (0.0, 0.0)), ((0.0, 0.0), (1.0, 1.0)), ((1.0, 1.0), (1.0, 0.0))],
    "O": [((0.2, 0.0), (0.8, 0.0)), ((0.8, 0.0), (1.0, 0.5)), ((1.0, 0.5), (0.8, 1.0)), ((0.8, 1.0), (0.2, 1.0)), ((0.2, 1.0), (0.0, 0.5)), ((0.0, 0.5), (0.2, 0.0))],
    "P": [((0.0, 1.0), (0.0, 0.0)), ((0.0, 0.0), (0.85, 0.0)), ((0.85, 0.0), (0.85, 0.5)), ((0.85, 0.5), (0.0, 0.5))],
    "R": [((0.0, 1.0), (0.0, 0.0)), ((0.0, 0.0), (0.85, 0.0)), ((0.85, 0.0), (0.85, 0.48)), ((0.85, 0.48), (0.0, 0.48)), ((0.4, 0.48), (0.95, 1.0))],
    "S": [((0.9, 0.1), (0.2, 0.0)), ((0.2, 0.0), (0.05, 0.45)), ((0.05, 0.45), (0.95, 0.55)), ((0.95, 0.55), (0.85, 1.0)), ((0.85, 1.0), (0.1, 0.9))],
    "T": [((0.0, 0.0), (1.0, 0.0)), ((0.5, 0.0), (0.5, 1.0))],
    "U": [((0.0, 0.0), (0.0, 0.85)), ((0.0, 0.85), (0.5, 1.0)), ((0.5, 1.0), (1.0, 0.85)), ((1.0, 0.85), (1.0, 0.0))],
    "V": [((0.0, 0.0), (0.5, 1.0)), ((0.5, 1.0), (1.0, 0.0))],
    "W": [((0.0, 0.0), (0.22, 1.0)), ((0.22, 1.0), (0.5, 0.45)), ((0.5, 0.45), (0.78, 1.0)), ((0.78, 1.0), (1.0, 0.0))],
    "Y": [((0.0, 0.0), (0.5, 0.48)), ((1.0, 0.0), (0.5, 0.48)), ((0.5, 0.48), (0.5, 1.0))],
    "!": [((0.5, 0.0), (0.5, 0.68)), ((0.5, 0.86), (0.5, 1.0))],
    "?": [((0.15, 0.15), (0.5, 0.0)), ((0.5, 0.0), (0.9, 0.25)), ((0.9, 0.25), (0.5, 0.55)), ((0.5, 0.55), (0.5, 0.72)), ((0.5, 0.88), (0.5, 1.0))],
}


def draw_manga_text(
    draw: ImageDraw.ImageDraw,
    lines: Sequence[str],
    cx: float,
    cy: float,
    char_w: float = 11.0,
    char_h: float = 18.0,
    gap_x: float = 5.0,
    gap_y: float = 7.0,
    fill: tuple[int, int, int] = (20, 20, 22),
    stroke_w: int = 3,
) -> None:
    """Draw deterministic bold comic glyphs centered at (cx, cy)."""
    total_h = len(lines) * char_h + max(0, len(lines) - 1) * gap_y
    y0 = cy - total_h * 0.5
    for row_idx, line in enumerate(lines):
        chars = [c for c in line.upper() if c in _GLYPH_STROKES or c == " "]
        row_w = len(chars) * char_w + max(0, len(chars) - 1) * gap_x
        x0 = cx - row_w * 0.5
        ry = y0 + row_idx * (char_h + gap_y)
        for col_idx, ch in enumerate(chars):
            if ch == " ":
                continue
            gx = x0 + col_idx * (char_w + gap_x)
            for (ax, ay), (bx, by) in _GLYPH_STROKES[ch]:
                draw.line(
                    [(gx + ax * char_w, ry + ay * char_h), (gx + bx * char_w, ry + by * char_h)],
                    fill=fill,
                    width=stroke_w,
                )


def _apply_screentone_block(arr: np.ndarray, x0: int, y0: int, x1: int, y1: int, pitch: int = 8, radius: float = 2.0, tone: int = 235) -> None:
    yy, xx = np.mgrid[y0:y1, x0:x1]
    dx = (xx % pitch) - pitch * 0.5
    dy = (yy % pitch) - pitch * 0.5
    dots = (dx * dx + dy * dy) <= (radius * radius)
    patch = arr[y0:y1, x0:x1]
    patch[:, :, :] = tone
    patch[dots] = (32, 32, 34)


@dataclass
class EnhancementSample:
    name: str
    is_grayscale: bool
    lr_image: np.ndarray
    hr_gt: np.ndarray
    policy_test_width: int
    policy_test_height: int
    roi_box: tuple[int, int, int, int]  # (x0, y0, x1, y1) inside hr_gt


def build_enhancement_fixtures(seed: int = 101) -> list[EnhancementSample]:
    """Generate clean HR manga/color comic pages and degraded 0.5x LR inputs for 2x comparison."""
    samples: list[EnhancementSample] = []

    # 1. Low/medium-res B&W manga page (392x572 -> 784x1144, matching Bryan's B&W manga scale)
    bw_w, bw_h = 784, 1144
    bw = Image.new("RGB", (bw_w, bw_h), (249, 248, 246))
    arr_bw = np.array(bw)
    _apply_screentone_block(arr_bw, 48, 48, 736, 460, pitch=8, radius=1.9, tone=244)
    _apply_screentone_block(arr_bw, 48, 500, 380, 1080, pitch=10, radius=2.3, tone=236)
    bw = Image.fromarray(arr_bw)
    draw = ImageDraw.Draw(bw)
    # Crisp panel frames
    draw.rectangle([44, 44, 740, 464], outline=(16, 16, 18), width=4)
    draw.rectangle([44, 496, 384, 1084], outline=(16, 16, 18), width=4)
    draw.rectangle([404, 496, 740, 1084], outline=(16, 16, 18), width=4)
    # Action speedlines inside lower-right panel
    for k in range(28):
        ang = -0.35 + k * 0.025
        draw.line([(420, 790), (735, int(790 + math.tan(ang) * 320))], fill=(24, 24, 26), width=2)
    # Speech bubble with sharp lettering
    draw.ellipse([110, 120, 360, 320], fill=(252, 252, 252), outline=(14, 14, 16), width=5)
    draw_manga_text(draw, ["WAIT!", "LOOK"], 235, 220, char_w=16, char_h=24, gap_x=7, gap_y=10, fill=(14, 14, 16), stroke_w=4)
    draw.ellipse([440, 560, 690, 740], fill=(252, 252, 252), outline=(14, 14, 16), width=5)
    draw_manga_text(draw, ["CLICK", "ZOOM!"], 565, 650, char_w=15, char_h=22, gap_x=6, gap_y=9, fill=(14, 14, 16), stroke_w=3)

    lr_bw_pil = bw.resize((bw_w // 2, bw_h // 2), Image.Resampling.BILINEAR).filter(ImageFilter.GaussianBlur(0.55))
    buf = io.BytesIO()
    lr_bw_pil.save(buf, format="JPEG", quality=68)
    buf.seek(0)
    lr_bw = np.array(Image.open(buf).convert("RGB"))
    samples.append(
        EnhancementSample(
            name="bw_manga_784x1145_sim",
            is_grayscale=True,
            lr_image=lr_bw,
            hr_gt=np.array(bw),
            policy_test_width=784,
            policy_test_height=1145,
            roi_box=(100, 110, 380, 340),
        )
    )

    # 2. Color comic page (392x572 -> 784x1144 inside policy <1200px cutoff, contrasting 1988x3057 policy skip)
    c_w, c_h = 784, 1144
    col = Image.new("RGB", (c_w, c_h), (250, 246, 240))
    dc = ImageDraw.Draw(col)
    # Vibrant comic sky + crimson/vermilion cape + inked contours
    for y in range(48, 520, 4):
        frac = (y - 48) / 472.0
        r = int(52 + 120 * frac)
        g = int(118 + 80 * frac)
        b = int(204 + 35 * (1 - frac))
        dc.rectangle([48, y, 736, min(y + 4, 520)], fill=(r, g, b))
    dc.rectangle([44, 44, 740, 524], outline=(18, 16, 20), width=5)
    dc.polygon([(200, 515), (360, 220), (540, 515)], fill=(217, 58, 30), outline=(18, 16, 20), width=4)
    dc.rectangle([44, 548, 740, 1084], fill=(238, 224, 198), outline=(18, 16, 20), width=5)
    dc.rectangle([70, 575, 420, 1055], fill=(64, 132, 166), outline=(18, 16, 20), width=4)
    dc.ellipse([440, 620, 710, 840], fill=(254, 252, 248), outline=(18, 16, 20), width=5)
    draw_manga_text(dc, ["HOLD", "LINE!"], 575, 730, char_w=16, char_h=24, gap_x=7, gap_y=9, fill=(18, 16, 20), stroke_w=4)

    lr_col_pil = col.resize((c_w // 2, c_h // 2), Image.Resampling.BILINEAR).filter(ImageFilter.GaussianBlur(0.6))
    buf_c = io.BytesIO()
    lr_col_pil.save(buf_c, format="JPEG", quality=62)
    buf_c.seek(0)
    lr_col = np.array(Image.open(buf_c).convert("RGB"))
    samples.append(
        EnhancementSample(
            name="color_comic_784x1145_sim",
            is_grayscale=False,
            lr_image=lr_col,
            hr_gt=np.array(col),
            policy_test_width=784,
            policy_test_height=1145,
            roi_box=(430, 610, 720, 850),
        )
    )
    return samples


@dataclass
class LabeledBubble:
    box: tuple[int, int, int, int]  # (x0, y0, x1, y1) in full-res coords
    category: str


@dataclass
class BubblePageFixture:
    page_id: str
    category: str
    image: np.ndarray
    gt_bubbles: list[LabeledBubble]
    negative_notes: list[str] = field(default_factory=list)


def build_bubble_zoom_fixtures(seed: int = 202) -> list[BubblePageFixture]:
    """Generate 12 synthetic pages across 6 speech-bubble categories (w=1000, h=1400)."""
    rng = random.Random(seed)
    w, h = 1000, 1400
    fixtures: list[BubblePageFixture] = []

    def _base_page(panel_fill: tuple[int, int, int] = (232, 232, 234)) -> tuple[Image.Image, ImageDraw.ImageDraw]:
        img = Image.new("RGB", (w, h), (250, 249, 246))
        dr = ImageDraw.Draw(img)
        dr.rectangle([40, 40, 960, 680], fill=panel_fill, outline=(22, 22, 24), width=5)
        dr.rectangle([40, 710, 960, 1360], fill=(panel_fill[0] - 12, panel_fill[1] - 12, panel_fill[2] - 10), outline=(22, 22, 24), width=5)
        # Background crosshatch artwork lines that stop clear of bubbles
        for y in range(80, 650, 36):
            dr.line([(70, y), (930, y + 18)], fill=(140, 142, 148), width=2)
        for y in range(740, 1330, 36):
            dr.line([(70, y + 12), (930, y)], fill=(128, 130, 136), width=2)
        return img, dr

    def _add_clean_bubble(dr: ImageDraw.ImageDraw, x0: int, y0: int, x1: int, y1: int, lines: list[str]) -> LabeledBubble:
        dr.ellipse([x0, y0, x1, y1], fill=(252, 252, 252), outline=(18, 18, 20), width=5)
        draw_manga_text(dr, lines, (x0 + x1) * 0.5, (y0 + y1) * 0.5, char_w=13, char_h=20, gap_x=6, gap_y=8, fill=(18, 18, 20), stroke_w=3)
        return LabeledBubble((x0, y0, x1, y1), "clean_closed")

    # Pages 0-1: clean_closed
    for idx in range(2):
        img, dr = _base_page((215, 215, 218))
        gts = [
            _add_clean_bubble(dr, 100 + idx * 30, 95, 390 + idx * 30, 295, ["HEY!", "COME", "LOOK!"]),
            _add_clean_bubble(dr, 540 - idx * 20, 190, 860 - idx * 20, 400, ["FAST", "READER"]),
            _add_clean_bubble(dr, 140, 780 + idx * 25, 450, 980 + idx * 25, ["NEXT", "PAGE"]),
            _add_clean_bubble(dr, 540, 920 - idx * 25, 870, 1140 - idx * 25, ["NICE", "ZOOM!"]),
        ]
        fixtures.append(BubblePageFixture(f"bubble_clean_{idx}", "clean_closed", np.array(img), gts))

    # Pages 2-3: spiky_tailed
    for idx in range(2):
        img, dr = _base_page((205, 206, 212))
        gts = []
        centers = [(280, 250, ["BOOM!", "RUN!"]), (700, 420, ["WAIT", "NOW!"]), (320, 980, ["WHO?", "ME?!"]), (720, 1120, ["YES!", "YOU!"])]
        for cx, cy, words in centers:
            rx, ry = 135, 95
            pts = []
            for k in range(20):
                ang = (2 * math.pi * k) / 20
                mul = 1.18 if k % 2 == 0 else 0.90
                if idx == 0 and k == 5:
                    pts.append((cx + rx * 0.35, cy + ry * 1.45))  # explicit speech tail
                else:
                    pts.append((cx + math.cos(ang) * rx * mul, cy + math.sin(ang) * ry * mul))
            dr.polygon(pts, fill=(252, 252, 252), outline=(16, 16, 18), width=5)
            draw_manga_text(dr, words, cx, cy, char_w=13, char_h=20, gap_x=6, gap_y=8, fill=(16, 16, 18), stroke_w=3)
            xs = [p[0] for p in pts]
            ys = [p[1] for p in pts]
            gts.append(LabeledBubble((int(min(xs)), int(min(ys)), int(max(xs)), int(max(ys))), "spiky_tailed"))
        fixtures.append(BubblePageFixture(f"bubble_spiky_{idx}", "spiky_tailed", np.array(img), gts))

    # Pages 4-5: broken_outline (bright white background panel with 2-3 px ink gaps in bubble rim!)
    for idx in range(2):
        img, dr = _base_page((245, 245, 245))
        gts = []
        boxes = [(110, 110, 400, 310, ["GAP", "TEST!"]), (550, 230, 860, 440, ["OPEN", "RIM!"]), (150, 820, 470, 1040, ["INK", "BREAK"])]
        for x0, y0, x1, y1, words in boxes:
            dr.ellipse([x0, y0, x1, y1], fill=(252, 252, 252), outline=(20, 20, 22), width=4)
            # Punch 3 px bright gaps in the bubble outline so naive 4-connected paper floods leak out
            cx = (x0 + x1) // 2
            dr.rectangle([cx - 1, y0 - 2, cx + 1, y0 + 7], fill=(246, 246, 246))
            if idx == 1:
                cy = (y0 + y1) // 2
                dr.rectangle([x1 - 7, cy - 1, x1 + 2, cy + 1], fill=(246, 246, 246))
            draw_manga_text(dr, words, (x0 + x1) * 0.5, (y0 + y1) * 0.5, char_w=13, char_h=20, gap_x=6, gap_y=8, fill=(18, 18, 20), stroke_w=3)
            gts.append(LabeledBubble((x0, y0, x1, y1), "broken_outline"))
        fixtures.append(BubblePageFixture(f"bubble_broken_{idx}", "broken_outline", np.array(img), gts))

    # Pages 6-7: dark_inverted (black flashback bubble with white lettering inside!)
    for idx in range(2):
        img, dr = _base_page((205, 205, 208))
        gts = []
        boxes = [(120, 130, 430, 340, ["DARK", "ECHO"]), (520, 260, 850, 470, ["COLD", "NIGHT"]), (220, 840, 560, 1080, ["STAY", "BACK!"])]
        for x0, y0, x1, y1, words in boxes:
            dr.ellipse([x0, y0, x1, y1], fill=(24, 24, 28), outline=(235, 235, 238), width=4)
            draw_manga_text(dr, words, (x0 + x1) * 0.5, (y0 + y1) * 0.5, char_w=14, char_h=21, gap_x=6, gap_y=8, fill=(244, 244, 246), stroke_w=3)
            gts.append(LabeledBubble((x0, y0, x1, y1), "dark_inverted"))
        fixtures.append(BubblePageFixture(f"bubble_dark_{idx}", "dark_inverted", np.array(img), gts))

    # Pages 8-9: tinted_screentone (mid-gray luma ~138-146 bubble interior below MIN_SEED_LUMA=165)
    for idx in range(2):
        img, dr = _base_page((198, 198, 202))
        gts = []
        boxes = [(120, 140, 420, 340, ["SOFT", "MIND"]), (540, 220, 860, 430, ["WHIS", "PER!"]), (240, 860, 560, 1080, ["GREY", "TONE"])]
        for x0, y0, x1, y1, words in boxes:
            tone = 146 if idx == 0 else 138
            dr.ellipse([x0, y0, x1, y1], fill=(tone, tone, tone + 2), outline=(18, 18, 20), width=5)
            draw_manga_text(dr, words, (x0 + x1) * 0.5, (y0 + y1) * 0.5, char_w=13, char_h=20, gap_x=6, gap_y=8, fill=(16, 16, 18), stroke_w=3)
            gts.append(LabeledBubble((x0, y0, x1, y1), "tinted_screentone"))
        fixtures.append(BubblePageFixture(f"bubble_tinted_{idx}", "tinted_screentone", np.array(img), gts))

    # Pages 10-11: hard_negatives (bright clouds/eyes/hands + empty boxes; 1 real bubble + 4 distractors)
    for idx in range(2):
        img, dr = _base_page((165, 175, 192))
        # Distractor 1: White sky/cloud blobs with zero lettering
        dr.ellipse([80, 80, 360, 270], fill=(248, 248, 250), outline=(40, 44, 52), width=3)
        # Distractor 2: Face/eye large oval mark inside white oval (fails MAX_MARK)
        dr.ellipse([540, 90, 820, 300], fill=(250, 250, 250), outline=(24, 24, 28), width=4)
        dr.ellipse([610, 140, 750, 250], fill=(24, 24, 28))
        # Distractor 3: White hand/glove strokes (2 long curved lines, < MIN_LETTERS/MIN_ROW)
        dr.ellipse([110, 780, 390, 1010], fill=(248, 248, 250), outline=(22, 22, 24), width=4)
        dr.line([(160, 840), (340, 860)], fill=(20, 20, 22), width=6)
        dr.line([(160, 940), (320, 910)], fill=(20, 20, 22), width=6)
        # Distractor 4: Scatter specks inside empty bright oval
        dr.ellipse([540, 780, 840, 1000], fill=(250, 250, 250), outline=(22, 22, 24), width=4)
        for _ in range(10):
            rx = rng.randint(580, 800)
            ry = rng.randint(820, 960)
            dr.rectangle([rx, ry, rx + 2, ry + 2], fill=(20, 20, 22))
        # 1 real positive control bubble at bottom center
        gts = [_add_clean_bubble(dr, 330, 1090, 670, 1300, ["REAL", "TEXT!"])]
        fixtures.append(
            BubblePageFixture(
                f"bubble_hardneg_{idx}",
                "hard_negatives",
                np.array(img),
                gts,
                negative_notes=["empty_cloud", "large_eye_mark", "hand_strokes", "noise_specks"],
            )
        )
    return fixtures


@dataclass
class PanelPageFixture:
    page_id: str
    layout_type: str
    right_to_left: bool
    image: np.ndarray
    gt_boxes: list[tuple[int, int, int, int]]  # ordered in exact ground-truth reading order!


def build_panel_fixtures() -> list[PanelPageFixture]:
    """Generate 8 synthetic manga/comic layouts with ground-truth boxes & RTL/LTR reading order."""
    w, h = 1000, 1400
    fixtures: list[PanelPageFixture] = []

    def _draw_panels(
        bg_color: tuple[int, int, int],
        panel_specs: list[tuple[int, int, int, int]],
        panel_fill: tuple[int, int, int] = (232, 232, 236),
        border_color: tuple[int, int, int] = (20, 20, 22),
    ) -> np.ndarray:
        img = Image.new("RGB", (w, h), bg_color)
        dr = ImageDraw.Draw(img)
        for idx, (x0, y0, x1, y1) in enumerate(panel_specs):
            tone = max(40, panel_fill[0] - (idx % 3) * 14)
            dr.rectangle([x0, y0, x1, y1], fill=(tone, tone, tone + 4), outline=border_color, width=5)
            # Add interior art strokes so panel has >=0.55 non-paper fill & realistic interior ink
            for sy in range(y0 + 18, y1 - 14, 18):
                dr.line([(x0 + 16, sy), (x1 - 16, sy + 4)], fill=(120, 122, 128), width=4)
            dr.ellipse([x0 + 30, y0 + 28, min(x1 - 24, x0 + 180), min(y1 - 24, y0 + 150)], fill=(140, 142, 148), outline=border_color, width=3)
        return np.array(img)

    # 0. Standard grid RTL (white gutter)
    grid_rtl = [
        (520, 60, 940, 440), (60, 60, 480, 440),
        (520, 480, 940, 900), (60, 480, 480, 900),
        (60, 940, 940, 1340),
    ]
    fixtures.append(PanelPageFixture("panel_grid_rtl", "standard_grid", True, _draw_panels((252, 252, 252), grid_rtl), grid_rtl))

    # 1. Standard grid LTR (white gutter)
    grid_ltr = [
        (60, 60, 480, 440), (520, 60, 940, 440),
        (60, 480, 480, 900), (520, 480, 940, 900),
        (60, 940, 940, 1340),
    ]
    fixtures.append(PanelPageFixture("panel_grid_ltr", "standard_grid", False, _draw_panels((252, 252, 252), grid_ltr), grid_ltr))

    # 2. Staggered overlapping grid RTL (no full-width horizontal clear line!)
    stag_rtl = [
        (530, 60, 940, 740),   # tall right column spanning upper + middle
        (60, 60, 490, 420),    # top-left
        (60, 460, 490, 920),   # mid-left overlaps BOTH right column panels vertically!
        (530, 780, 940, 1340), # bottom-right
        (60, 960, 490, 1340),  # bottom-left
    ]
    fixtures.append(PanelPageFixture("panel_staggered_rtl", "staggered", True, _draw_panels((252, 252, 252), stag_rtl), stag_rtl))

    # 3. Staggered overlapping grid LTR
    stag_ltr = [
        (60, 60, 470, 740),
        (510, 60, 940, 420),
        (510, 460, 940, 920),
        (60, 780, 470, 1340),
        (510, 960, 940, 1340),
    ]
    fixtures.append(PanelPageFixture("panel_staggered_ltr", "staggered", False, _draw_panels((252, 252, 252), stag_ltr), stag_ltr))

    # 4. Black-gutter flashback RTL
    black_rtl = [
        (520, 70, 930, 520), (70, 70, 480, 520),
        (520, 570, 930, 1330), (70, 570, 480, 1330),
    ]
    fixtures.append(PanelPageFixture("panel_black_gutter_rtl", "black_gutter", True, _draw_panels((16, 16, 18), black_rtl, panel_fill=(210, 210, 214), border_color=(242, 242, 246)), black_rtl))

    # 5. Black-gutter flashback LTR
    black_ltr = [
        (70, 70, 480, 520), (520, 70, 930, 520),
        (70, 570, 480, 1330), (520, 570, 930, 1330),
    ]
    fixtures.append(PanelPageFixture("panel_black_gutter_ltr", "black_gutter", False, _draw_panels((16, 16, 18), black_ltr, panel_fill=(210, 210, 214), border_color=(242, 242, 246)), black_ltr))

    # 6. Slanted / diagonal cut polygons (white gutter)
    img_diag = Image.new("RGB", (w, h), (252, 252, 252))
    dd = ImageDraw.Draw(img_diag)
    poly_top = [(60, 60), (940, 60), (940, 520), (60, 740)]
    poly_bot = [(60, 790), (940, 570), (940, 1340), (60, 1340)]
    dd.polygon(poly_top, fill=(158, 160, 166), outline=(18, 18, 20), width=5)
    dd.polygon(poly_bot, fill=(142, 144, 150), outline=(18, 18, 20), width=5)
    fixtures.append(
        PanelPageFixture(
            "panel_diagonal_rtl",
            "diagonal",
            True,
            np.array(img_diag),
            [(60, 60, 940, 740), (60, 570, 940, 1340)],
        )
    )

    # 7. Borderless full-bleed hero + enclosed inset panel
    img_bleed = Image.new("RGB", (w, h), (162, 166, 174))
    db = ImageDraw.Draw(img_bleed)
    for y in range(40, 1360, 28):
        db.line([(0, y), (w, y)], fill=(120, 124, 132), width=6)
    db.rectangle([540, 820, 930, 1320], fill=(252, 252, 252))  # white halo gutter around inset
    db.rectangle([560, 840, 910, 1300], fill=(148, 150, 156), outline=(16, 16, 18), width=5)
    fixtures.append(
        PanelPageFixture(
            "panel_bleed_inset_rtl",
            "bleed_inset",
            True,
            np.array(img_bleed),
            [(0, 0, 1000, 1400), (560, 840, 910, 1300)],
        )
    )
    return fixtures


@dataclass
class AudioSceneSample:
    sample_id: str
    mood: str
    image: np.ndarray


def build_audio_scene_fixtures(seed: int = 303) -> tuple[list[AudioSceneSample], list[AudioSceneSample]]:
    """Generate 30 labeled mood pages (5 moods x 6) + a 15-page sequential chapter for hysteresis."""
    rng = random.Random(seed)
    w, h = 512, 720
    moods = ["rain_storm", "city_night", "action_battle", "quiet_slice_of_life", "horror_suspense"]

    def _render(mood: str, variant: int) -> np.ndarray:
        if mood == "rain_storm":
            img = Image.new("RGB", (w, h), (58, 72, 96))
            dr = ImageDraw.Draw(img)
            dr.rectangle([28, 32, w - 28, h - 32], fill=(42, 54, 78), outline=(14, 18, 28), width=4)
            for k in range(180 + variant * 12):
                x = rng.randint(36, w - 44)
                y = rng.randint(40, h - 90)
                dr.line([(x, y), (x - 10, y + 48)], fill=(185, 206, 232), width=2)
            return np.array(img)

        if mood == "city_night":
            img = Image.new("RGB", (w, h), (18, 22, 36))
            dr = ImageDraw.Draw(img)
            # Skyline silhouettes + warm/neon lit building windows
            for bx in range(28, w - 48, 74):
                bh = rng.randint(240, 480)
                dr.rectangle([bx, h - bh, bx + 64, h - 24], fill=(12, 14, 24), outline=(45, 55, 82), width=2)
                for wy in range(h - bh + 20, h - 44, 26):
                    for wx in range(bx + 10, bx + 54, 18):
                        if rng.random() > 0.35:
                            col = (242, 198, 92) if (wx + wy) % 2 == 0 else (92, 198, 242)
                            dr.rectangle([wx, wy, wx + 8, wy + 12], fill=col)
            return np.array(img)

        if mood == "action_battle":
            img = Image.new("RGB", (w, h), (242, 238, 230))
            dr = ImageDraw.Draw(img)
            cx, cy = w // 2 + (variant - 3) * 12, h // 2
            # Dense radial burst speedlines (high edge density, multi-angle convergence, bright center)
            for k in range(72):
                ang = (2 * math.pi * k) / 72
                dr.line([(cx + math.cos(ang) * 40, cy + math.sin(ang) * 40), (cx + math.cos(ang) * 460, cy + math.sin(ang) * 460)], fill=(18, 16, 20), width=4)
            dr.polygon([(cx - 110, cy - 30), (cx + 120, cy), (cx - 40, cy + 120)], fill=(217, 58, 30), outline=(14, 14, 16), width=4)
            return np.array(img)

        if mood == "quiet_slice_of_life":
            img = Image.new("RGB", (w, h), (250, 246, 238))
            dr = ImageDraw.Draw(img)
            dr.rectangle([36, 40, w - 36, h // 2 - 16], fill=(246, 242, 234), outline=(30, 28, 30), width=3)
            dr.rectangle([36, h // 2 + 16, w - 36, h - 40], fill=(244, 238, 228), outline=(30, 28, 30), width=3)
            # Gentle rounded dialog bubble & sparse horizon line
            dr.line([(48, 250), (w - 48, 250)], fill=(120, 118, 112), width=2)
            dr.ellipse([140, 80, 380, 200], fill=(254, 254, 252), outline=(28, 28, 30), width=3)
            draw_manga_text(dr, ["CALM", "DAY"], 260, 140, char_w=10, char_h=15, gap_x=5, gap_y=6, fill=(28, 28, 30), stroke_w=2)
            return np.array(img)

        # horror_suspense: heavy solid black ink, harsh off-white vignette scratch
        img = Image.new("RGB", (w, h), (10, 10, 12))
        dr = ImageDraw.Draw(img)
        dr.ellipse([w // 2 - 44, h // 2 - 90, w // 2 + 44, h // 2 + 20], fill=(185, 182, 178))
        dr.ellipse([w // 2 - 22, h // 2 - 54, w // 2 - 8, h // 2 - 38], fill=(8, 8, 10))
        dr.ellipse([w // 2 + 8, h // 2 - 54, w // 2 + 22, h // 2 - 38], fill=(8, 8, 10))
        for k in range(18):
            y = 40 + k * 34 + (variant * 3)
            dr.line([(16, y), (110 + (k % 3) * 20, y + 6)], fill=(65, 65, 70), width=2)
        return np.array(img)

    dataset: list[AudioSceneSample] = []
    for mood in moods:
        for v in range(6):
            dataset.append(AudioSceneSample(f"{mood}_{v}", mood, _render(mood, v)))

    # Realistic 15-page chapter arc with deliberate single-page "flashback/impact" spikes
    sequence_moods = [
        "quiet_slice_of_life", "quiet_slice_of_life", "quiet_slice_of_life",
        "city_night", "city_night",
        "rain_storm",  # single cut-in rain page -> hysteresis should NOT thrash audio track
        "city_night", "city_night",
        "action_battle", "action_battle", "action_battle",
        "quiet_slice_of_life",  # 1 breath frame mid-fight -> should hold tension or wait 2nd page
        "horror_suspense", "horror_suspense", "horror_suspense",
    ]
    chapter_seq = [
        AudioSceneSample(f"ch_p{i:02d}", m, _render(m, i % 6))
        for i, m in enumerate(sequence_moods)
    ]
    return dataset, chapter_seq
