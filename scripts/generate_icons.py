#!/usr/bin/env python3
"""Generate Android adaptive, legacy, round, monochrome, and showcase icons.

Reads the 6 high-resolution source PNG/JPG emblems for the Pharos Suite apps
and outputs:
  - app-<name>/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png
  - app-<name>/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_round.png
  - app-<name>/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground.png
  - app-<name>/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
  - app-<name>/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml
  - app-<name>/src/main/res/drawable/ic_launcher_background.xml
  - app-<name>/src/main/res/drawable/ic_launcher_monochrome.xml
  - docs/assets/icons/<name>.png (256x256 rounded square for README)

Usage:
  python scripts/generate_icons.py [--source-dir <dir>]
"""

from __future__ import annotations

import argparse
import os
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, Tuple

import numpy as np
from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parent.parent

LEGACY_SIZES: Dict[str, int] = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

ADAPTIVE_SIZES: Dict[str, int] = {
    "mdpi": 108,
    "hdpi": 162,
    "xhdpi": 216,
    "xxhdpi": 324,
    "xxxhdpi": 432,
}

SHOWCASE_SIZE = 256
CORNER_RADIUS_RATIO = 0.22
SUPERSAMPLE = 4
WORK_SIZE = 1024


@dataclass(frozen=True)
class AppIconSpec:
    name: str
    module_dir: str
    source_filename: str
    # Optical scale for adaptive 108dp foreground so emblem sits comfortably inside 66dp circle
    adaptive_scale: float
    # Normalized shift (dx, dy) in source image fraction before compositing
    adaptive_shift: Tuple[float, float]
    # Shift for legacy/round/showcase masks
    legacy_shift: Tuple[float, float]
    # Background XML mode: "solid" or "diagonal" (TL -> BR)
    bg_mode: str
    # Minimalist 108x108 Android vector paths for themed monochrome launcher icons
    monochrome_xml: str


APP_SPECS: Tuple[AppIconSpec, ...] = (
    AppIconSpec(
        name="contacts",
        module_dir="app-contacts",
        source_filename="pharos_contacts_icon_v2_1798173726652.jpg",
        adaptive_scale=0.80,
        adaptive_shift=(0.0, 0.0),
        legacy_shift=(0.0, 0.0),
        bg_mode="solid",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- ID card outline -->
    <path
        android:fillColor="#00000000"
        android:pathData="M34,37 L74,37 C77.3,37 80,39.7 80,43 L80,65 C80,68.3 77.3,71 74,71 L34,71 C30.7,71 28,68.3 28,65 L28,43 C28,39.7 30.7,37 34,37 Z"
        android:strokeWidth="4"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineJoin="round" />
    <!-- Avatar head -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M43,45 A4.5,4.5 0 1,1 42.99,45 Z" />
    <!-- Avatar shoulders -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M35,61 C35,56.5 38.6,54 43,54 C47.4,54 51,56.5 51,61 L51,62.5 C51,63.3 50.3,64 49.5,64 L36.5,64 C35.7,64 35,63.3 35,62.5 Z" />
    <!-- Beacon accent dot -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M73.5,42.5 A1.8,1.8 0 1,1 73.49,42.5 Z" />
    <!-- Detail lines -->
    <path
        android:fillColor="#00000000"
        android:pathData="M57,51 L71,51 M57,58 L71,58"
        android:strokeWidth="3.2"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
</vector>
""",
    ),
    AppIconSpec(
        name="dialer",
        module_dir="app-dialer",
        source_filename="pharos_dialer_logo_v3_1798173671719.jpg",
        adaptive_scale=0.78,
        adaptive_shift=(0.0, 0.0),
        legacy_shift=(0.0, 0.0),
        bg_mode="diagonal",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Handset -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M36.5,43.5 C34,46 33.5,49.8 35.4,54.2 C38.1,60.6 43.4,66.2 49.8,69.6 C54.1,71.9 58.2,72 61.1,69.4 L64.2,66.6 C65.7,65.2 65.5,62.8 63.9,61.6 L58.6,57.8 C57.2,56.8 55.3,57 54.2,58.3 L52.3,60.4 C49.1,58.7 46.2,55.9 44.3,52.7 L46.6,50.8 C47.9,49.7 48.2,47.8 47.2,46.4 L43.4,41 C42.2,39.3 39.8,39.1 38.4,40.6 Z" />
    <!-- Beacon core dot -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M54,48 A4.2,4.2 0 1,1 53.99,48 Z" />
    <!-- Inner signal arc -->
    <path
        android:fillColor="#00000000"
        android:pathData="M54,41 C59.8,41 64.5,45.7 64.5,51.5"
        android:strokeWidth="3.6"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
    <!-- Outer subtle signal arc -->
    <path
        android:fillColor="#00000000"
        android:pathData="M54,34 C63.7,34 71.5,41.8 71.5,51.5"
        android:strokeWidth="2.8"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
</vector>
""",
    ),
    AppIconSpec(
        name="calendar",
        module_dir="app-calendar",
        source_filename="pharos_calendar_logo_1798173614535.jpg",
        adaptive_scale=0.76,
        adaptive_shift=(0.0, 0.0),
        legacy_shift=(0.0, 0.0),
        bg_mode="solid",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Calendar body -->
    <path
        android:fillColor="#00000000"
        android:pathData="M37,37 L71,37 C74.3,37 77,39.7 77,43 L77,69 C77,72.3 74.3,75 71,75 L37,75 C33.7,75 31,72.3 31,69 L31,43 C31,39.7 33.7,37 37,37 Z"
        android:strokeWidth="4"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineJoin="round" />
    <!-- Header divider and binding rings -->
    <path
        android:fillColor="#00000000"
        android:pathData="M31,47 L77,47 M42,32 L42,41 M66,32 L66,41"
        android:strokeWidth="3.6"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
    <!-- Highlighted day cell -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M39,61 L46,61 L46,68 L39,68 Z" />
    <!-- Secondary grid cells -->
    <path
        android:fillColor="#FFFFFFFF"
        android:fillAlpha="0.55"
        android:pathData="M39,52 L46,52 L46,58 L39,58 Z M50.5,52 L57.5,52 L57.5,58 L50.5,58 Z M62,52 L69,52 L69,58 L62,58 Z M50.5,61 L57.5,61 L57.5,68 L50.5,68 Z M62,61 L69,61 L69,68 L62,68 Z" />
</vector>
""",
    ),
    AppIconSpec(
        name="notes",
        module_dir="app-notes",
        source_filename="pharos_notes_logo_v2_1798173634620.jpg",
        adaptive_scale=0.69,
        adaptive_shift=(-0.032, 0.0),
        legacy_shift=(-0.02, 0.0),
        bg_mode="diagonal",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Document frame with folded corner -->
    <path
        android:fillColor="#00000000"
        android:pathData="M68,46 L68,39 L59,30 L37,30 C35.3,30 34,31.3 34,33 L34,75 C34,76.7 35.3,78 37,78 L65,78 C66.7,78 68,76.7 68,75 L68,62"
        android:strokeWidth="3.8"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round"
        android:strokeLineJoin="round" />
    <!-- Corner fold -->
    <path
        android:fillColor="#00000000"
        android:pathData="M59,30 L59,39 L68,39"
        android:strokeWidth="3.4"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineJoin="round" />
    <!-- Text lines -->
    <path
        android:fillColor="#00000000"
        android:pathData="M42,46 L60,46 M42,54 L60,54 M42,62 L53,62"
        android:strokeWidth="3.4"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
    <!-- Angled pen nib and shaft -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M58,67 L66,59 L70,63 L62,71 L54,73 Z" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M68,57 L74.5,50.5 C75.7,49.3 77.6,49.3 78.8,50.5 C80,51.7 80,53.6 78.8,54.8 L72,61 Z" />
</vector>
""",
    ),
    AppIconSpec(
        name="clock",
        module_dir="app-clock",
        source_filename="pharos_clock_logo_1798173630972.jpg",
        adaptive_scale=0.80,
        adaptive_shift=(0.0, 0.0),
        legacy_shift=(0.0, 0.0),
        bg_mode="solid",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Dial ring -->
    <path
        android:fillColor="#00000000"
        android:pathData="M54,31 A23,23 0 1,1 53.99,31 Z"
        android:strokeWidth="4"
        android:strokeColor="#FFFFFFFF" />
    <!-- Cardinal ticks -->
    <path
        android:fillColor="#00000000"
        android:pathData="M54,35 L54,39 M54,69 L54,73 M35,54 L39,54 M69,54 L73,54"
        android:strokeWidth="3.2"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
    <!-- Hands at 10:10 -->
    <path
        android:fillColor="#00000000"
        android:pathData="M54,54 L44.5,47.5 M54,54 L67,46.5"
        android:strokeWidth="3.8"
        android:strokeColor="#FFFFFFFF"
        android:strokeLineCap="round" />
    <!-- Center hub -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M54,51.2 A2.8,2.8 0 1,1 53.99,51.2 Z" />
</vector>
""",
    ),
    AppIconSpec(
        name="files",
        module_dir="app-files",
        source_filename="pharos_files_logo_final_1798173651470.jpg",
        adaptive_scale=0.68,
        adaptive_shift=(0.0, 0.0),
        legacy_shift=(0.0, 0.0),
        bg_mode="solid",
        monochrome_xml="""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Folder silhouette with lighthouse beam cutout -->
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M31,36 L47,36 L52,41 L77,41 L77,47 L57,52 L57,59 L77,64 L77,72 L59,72 L56,52 L50,53.5 L47,72 L31,72 Z" />
    <!-- Center lighthouse tower accent -->
    <path
        android:fillColor="#FFFFFFFF"
        android:fillAlpha="0.6"
        android:pathData="M50.5,53.5 L55.5,52 L58,72 L48,72 Z" />
</vector>
""",
    ),
)

ADAPTIVE_ICON_XML = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""


def _rgb_to_hex(rgb: Tuple[float, float, float]) -> str:
    r, g, b = (int(np.clip(round(c), 0, 255)) for c in rgb)
    return f"#{r:02X}{g:02X}{b:02X}"


def _fit_background_plane(arr: np.ndarray) -> Tuple[np.ndarray, Tuple[float, float, float], Tuple[float, float, float], Tuple[float, float, float]]:
    """Fit a linear RGB plane to the outer border for seamless gradient extension."""
    h, w, _ = arr.shape
    yy, xx = np.mgrid[0:h, 0:w]
    margin = max(16, min(h, w) // 25)
    border = (yy < margin) | (yy >= h - margin) | (xx < margin) | (xx >= w - margin)

    x_norm = xx / max(1, w - 1)
    y_norm = yy / max(1, h - 1)
    design = np.stack([x_norm[border], y_norm[border], np.ones(border.sum())], axis=1)
    coef, _, _, _ = np.linalg.lstsq(design, arr[border], rcond=None)

    plane = (
        x_norm[..., None] * coef[0]
        + y_norm[..., None] * coef[1]
        + coef[2]
    )
    plane = np.clip(plane, 0.0, 255.0)

    tl_color = tuple(float(v) for v in plane[0, 0])
    br_color = tuple(float(v) for v in plane[-1, -1])
    mean_color = tuple(float(v) for v in arr[border].mean(axis=0))
    return plane, tl_color, br_color, mean_color


def _make_background_xml(bg_mode: str, tl: Tuple[float, float, float], br: Tuple[float, float, float], mean_rgb: Tuple[float, float, float]) -> str:
    if bg_mode == "diagonal":
        start_hex = _rgb_to_hex(tl)
        end_hex = _rgb_to_hex(br)
        return f"""<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <gradient
        android:type="linear"
        android:angle="315"
        android:startColor="{start_hex}"
        android:endColor="{end_hex}" />
</shape>
"""
    solid_hex = _rgb_to_hex(mean_rgb)
    return f"""<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="{solid_hex}" />
</shape>
"""


def _soft_edge_mask(size: int, inner: float = 0.68, outer: float = 0.98) -> np.ndarray:
    """Create a smooth cosine feather mask that is 1.0 in the core and 0.0 at edges."""
    coords = np.linspace(-1.0, 1.0, size, dtype=np.float32)
    yy, xx = np.meshgrid(coords, coords, indexing="ij")
    # Smooth rounded-box (L4 norm) so corners feather cleanly with zero square seam
    dist = np.power(np.power(np.abs(xx), 4.0) + np.power(np.abs(yy), 4.0), 0.25)
    t = np.clip((dist - inner) / max(1e-5, outer - inner), 0.0, 1.0)
    alpha = 0.5 * (1.0 + np.cos(np.pi * t))
    return alpha


def _render_shifted_full_bleed(src: Image.Image, shift: Tuple[float, float]) -> Image.Image:
    """Shift a square source image slightly while filling edges from fitted plane."""
    arr = np.asarray(src.convert("RGB"), dtype=np.float32)
    plane, _, _, _ = _fit_background_plane(arr)
    canvas = Image.fromarray(plane.astype(np.uint8), mode="RGB")
    if shift == (0.0, 0.0):
        return src.convert("RGB")
    dx = int(round(shift[0] * WORK_SIZE))
    dy = int(round(shift[1] * WORK_SIZE))
    resized = src.convert("RGB").resize((WORK_SIZE, WORK_SIZE), Image.Resampling.LANCZOS)
    mask_arr = (_soft_edge_mask(WORK_SIZE, inner=0.72, outer=0.98) * 255.0).astype(np.uint8)
    mask = Image.fromarray(mask_arr, mode="L")
    base = canvas.resize((WORK_SIZE, WORK_SIZE), Image.Resampling.LANCZOS)
    base.paste(resized, (dx, dy), mask)
    return base


def _build_adaptive_foreground(src: Image.Image, spec: AppIconSpec) -> Image.Image:
    """Composite scaled emblem smoothly onto full-bleed background canvas."""
    src_rgb = src.convert("RGB").resize((WORK_SIZE, WORK_SIZE), Image.Resampling.LANCZOS)
    arr = np.asarray(src_rgb, dtype=np.float32)
    plane, _, _, _ = _fit_background_plane(arr)
    bg_img = Image.fromarray(plane.astype(np.uint8), mode="RGB")

    scaled_px = int(round(WORK_SIZE * spec.adaptive_scale))
    fg_img = src_rgb.resize((scaled_px, scaled_px), Image.Resampling.LANCZOS)

    mask_arr = (_soft_edge_mask(scaled_px, inner=0.66, outer=0.96) * 255.0).astype(np.uint8)
    mask = Image.fromarray(mask_arr, mode="L")

    dx = int(round(spec.adaptive_shift[0] * WORK_SIZE))
    dy = int(round(spec.adaptive_shift[1] * WORK_SIZE))
    paste_x = (WORK_SIZE - scaled_px) // 2 + dx
    paste_y = (WORK_SIZE - scaled_px) // 2 + dy

    result = bg_img.copy()
    result.paste(fg_img, (paste_x, paste_y), mask)
    return result.convert("RGBA")


def _apply_rounded_mask(img: Image.Image, size: int, radius_ratio: float) -> Image.Image:
    """Resize image and apply a supersampled rounded-square alpha mask."""
    hi = size * SUPERSAMPLE
    base = img.convert("RGBA").resize((hi, hi), Image.Resampling.LANCZOS)
    mask = Image.new("L", (hi, hi), 0)
    draw = ImageDraw.Draw(mask)
    radius = int(round(hi * radius_ratio))
    draw.rounded_rectangle((0, 0, hi - 1, hi - 1), radius=radius, fill=255)
    out = Image.new("RGBA", (hi, hi), (0, 0, 0, 0))
    out.paste(base, (0, 0), mask)
    return out.resize((size, size), Image.Resampling.LANCZOS)


def _apply_circle_mask(img: Image.Image, size: int) -> Image.Image:
    """Resize image and apply a supersampled circular alpha mask."""
    hi = size * SUPERSAMPLE
    base = img.convert("RGBA").resize((hi, hi), Image.Resampling.LANCZOS)
    mask = Image.new("L", (hi, hi), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, hi - 1, hi - 1), fill=255)
    out = Image.new("RGBA", (hi, hi), (0, 0, 0, 0))
    out.paste(base, (0, 0), mask)
    return out.resize((size, size), Image.Resampling.LANCZOS)


def _write_text(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8", newline="\n")


def _save_png(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, format="PNG", optimize=True)


def generate_app_icons(source_dir: Path, spec: AppIconSpec) -> None:
    src_path = source_dir / spec.source_filename
    if not src_path.is_file():
        raise FileNotFoundError(f"Missing source logo for {spec.name}: {src_path}")

    with Image.open(src_path) as raw:
        src = raw.convert("RGB")
        src_work = src.resize((WORK_SIZE, WORK_SIZE), Image.Resampling.LANCZOS)

    arr = np.asarray(src_work, dtype=np.float32)
    _, tl_rgb, br_rgb, mean_rgb = _fit_background_plane(arr)

    legacy_base = _render_shifted_full_bleed(src_work, spec.legacy_shift)
    adaptive_fg = _build_adaptive_foreground(src_work, spec)

    res_dir = REPO_ROOT / spec.module_dir / "src" / "main" / "res"

    # Legacy rounded-square & round launcher icons
    for density, px in LEGACY_SIZES.items():
        mipmap_dir = res_dir / f"mipmap-{density}"
        _save_png(_apply_rounded_mask(legacy_base, px, CORNER_RADIUS_RATIO), mipmap_dir / "ic_launcher.png")
        _save_png(_apply_circle_mask(legacy_base, px), mipmap_dir / "ic_launcher_round.png")

    # Adaptive 108dp foreground icons
    for density, px in ADAPTIVE_SIZES.items():
        mipmap_dir = res_dir / f"mipmap-{density}"
        fg_resized = adaptive_fg.resize((px, px), Image.Resampling.LANCZOS)
        _save_png(fg_resized, mipmap_dir / "ic_launcher_foreground.png")

    # Adaptive icon descriptors (API 26+)
    anydpi_dir = res_dir / "mipmap-anydpi-v26"
    _write_text(anydpi_dir / "ic_launcher.xml", ADAPTIVE_ICON_XML)
    _write_text(anydpi_dir / "ic_launcher_round.xml", ADAPTIVE_ICON_XML)

    # Background and monochrome drawables
    drawable_dir = res_dir / "drawable"
    _write_text(
        drawable_dir / "ic_launcher_background.xml",
        _make_background_xml(spec.bg_mode, tl_rgb, br_rgb, mean_rgb),
    )
    _write_text(drawable_dir / "ic_launcher_monochrome.xml", spec.monochrome_xml)

    # Documentation showcase icon (256x256 rounded square)
    showcase_path = REPO_ROOT / "docs" / "assets" / "icons" / f"{spec.name}.png"
    _save_png(_apply_rounded_mask(legacy_base, SHOWCASE_SIZE, CORNER_RADIUS_RATIO), showcase_path)

    print(
        f"[ok] {spec.name:8s} | scale={spec.adaptive_scale:.2f} "
        f"| bg={spec.bg_mode:8s} "
        f"({ _rgb_to_hex(tl_rgb) }->{ _rgb_to_hex(br_rgb) } / mean { _rgb_to_hex(mean_rgb) })"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Pharos Suite Android icons.")
    parser.add_argument(
        "--source-dir",
        type=Path,
        default=None,
        help="Directory containing the high-resolution source logo images (or set PHAROS_LOGO_DIR).",
    )
    args = parser.parse_args()

    source_dir = args.source_dir
    if source_dir is None:
        env_dir = os.environ.get("PHAROS_LOGO_DIR")
        if env_dir:
            source_dir = Path(env_dir)
        else:
            parser.error("Provide --source-dir <dir> or set PHAROS_LOGO_DIR.")

    for spec in APP_SPECS:
        generate_app_icons(source_dir, spec)
    print(f"Generated icons for {len(APP_SPECS)} apps.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
