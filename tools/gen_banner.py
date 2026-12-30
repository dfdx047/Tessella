#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (c) 2026 DFD (dfdx047)

"""Generates the official Tessella banner SVG (1600x450) matching the app's Liquid Glass & tessellation identity."""
import math
import os
import subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS_DIR = os.path.join(ROOT, "docs", "assets")
SVG_PATH = os.path.join(ASSETS_DIR, "tessella-banner.svg")
PNG_PATH = os.path.join(ASSETS_DIR, "tessella-banner.png")

W, H = 1600, 450


def build_tessellation_mesh():
    """Generates a subtle isometric triangular/hexagonal tessellation background."""
    lines = []
    polys = []
    nodes = []
    side = 74.0
    dx = side * math.sqrt(3) / 2.0
    dy = side / 2.0

    cols = int(W / dx) + 4
    rows = int(H / side) + 4

    pts = {}
    for c in range(-2, cols):
        for r in range(-2, rows):
            x = c * dx
            y = r * side + (dy if (c % 2 != 0) else 0.0)
            pts[(c, r)] = (x, y)

    # Highlighted translucent glass facets scattered with deterministic aesthetics
    highlights = {
        (1, 1): ("#38E1FF", 0.075),
        (2, 3): ("#5AB8FF", 0.065),
        (3, 0): ("#38E1FF", 0.055),
        (4, 4): ("#38E1FF", 0.050),
        (18, 1): ("#38E1FF", 0.070),
        (19, 3): ("#5AB8FF", 0.075),
        (20, 0): ("#38E1FF", 0.060),
        (21, 2): ("#38E1FF", 0.085),
        (22, 4): ("#5AB8FF", 0.055),
        (23, 1): ("#38E1FF", 0.060),
        (15, 0): ("#5AB8FF", 0.045),
        (16, 4): ("#38E1FF", 0.045),
        (7, 0): ("#38E1FF", 0.040),
        (10, 5): ("#5AB8FF", 0.040),
    }

    for (c, r), (x, y) in pts.items():
        # Distance from left-center focal glow to modulate line opacity subtly
        dist = math.hypot((x - 420) / 760.0, (y - 225) / 360.0)
        alpha = max(0.035, min(0.16, 0.17 - dist * 0.09))

        # Connect downward and right-diagonal neighbors for equilateral mesh
        neighbors = [
            (c, r + 1),
            (c + 1, r if (c % 2 == 0) else r + 1),
            (c + 1, r - 1 if (c % 2 == 0) else r),
        ]
        for nc, nr in neighbors:
            if (nc, nr) in pts:
                nx, ny = pts[(nc, nr)]
                lines.append(
                    f'<line x1="{x:.1f}" y1="{y:.1f}" x2="{nx:.1f}" y2="{ny:.1f}" '
                    f'stroke="#38E1FF" stroke-opacity="{alpha:.3f}" stroke-width="1"/>'
                )

        if (c, r) in highlights:
            color, op = highlights[(c, r)]
            # Build a diamond facet from this vertex
            p1 = pts.get((c, r))
            p2 = pts.get((c + 1, r - 1 if (c % 2 == 0) else r))
            p3 = pts.get((c + 1, r if (c % 2 == 0) else r + 1))
            p4 = pts.get((c, r + 1))
            if p1 and p2 and p3 and p4:
                poly_str = " ".join(f"{px:.1f},{py:.1f}" for px, py in (p1, p2, p3, p4))
                polys.append(
                    f'<polygon points="{poly_str}" fill="{color}" fill-opacity="{op:.3f}" '
                    f'stroke="{color}" stroke-opacity="{op * 2.2:.3f}" stroke-width="1"/>'
                )

        if (c + r) % 4 == 0 and 0 <= x <= W and 0 <= y <= H:
            node_a = max(0.10, min(0.45, 0.42 - dist * 0.25))
            nodes.append(
                f'<circle cx="{x:.1f}" cy="{y:.1f}" r="1.8" fill="#7FF3FF" fill-opacity="{node_a:.2f}"/>'
            )

    return "\n    ".join(polys), "\n    ".join(lines), "\n    ".join(nodes)


def build_svg():
    polys, lines, nodes = build_tessellation_mesh()
    return f'''<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">
  <defs>
    <!-- Deep dark space background -->
    <linearGradient id="bgGrad" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#05080D"/>
      <stop offset="48%" stop-color="#0A1320"/>
      <stop offset="100%" stop-color="#060B13"/>
    </linearGradient>

    <!-- Primary cyan radial glow -->
    <radialGradient id="glowLeft" cx="24%" cy="50%" r="44%">
      <stop offset="0%" stop-color="#38E1FF" stop-opacity="0.30"/>
      <stop offset="45%" stop-color="#38E1FF" stop-opacity="0.09"/>
      <stop offset="100%" stop-color="#38E1FF" stop-opacity="0"/>
    </radialGradient>

    <!-- Secondary deep azure accent glow -->
    <radialGradient id="glowRight" cx="84%" cy="22%" r="42%">
      <stop offset="0%" stop-color="#5AB8FF" stop-opacity="0.22"/>
      <stop offset="55%" stop-color="#1E60A8" stop-opacity="0.06"/>
      <stop offset="100%" stop-color="#0A1320" stop-opacity="0"/>
    </radialGradient>

    <!-- Liquid Glass central card fill -->
    <linearGradient id="glassFill" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#132236" stop-opacity="0.78"/>
      <stop offset="50%" stop-color="#0B1523" stop-opacity="0.72"/>
      <stop offset="100%" stop-color="#0E1B2D" stop-opacity="0.80"/>
    </linearGradient>

    <!-- Specular glass sheen -->
    <linearGradient id="glassSheen" x1="0%" y1="0%" x2="0%" y2="100%">
      <stop offset="0%" stop-color="#FFFFFF" stop-opacity="0.14"/>
      <stop offset="32%" stop-color="#38E1FF" stop-opacity="0.03"/>
      <stop offset="100%" stop-color="#FFFFFF" stop-opacity="0"/>
    </linearGradient>

    <!-- Specular rim gradient -->
    <linearGradient id="glassRim" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#B8F7FF" stop-opacity="0.72"/>
      <stop offset="30%" stop-color="#38E1FF" stop-opacity="0.35"/>
      <stop offset="70%" stop-color="#5AB8FF" stop-opacity="0.24"/>
      <stop offset="100%" stop-color="#38E1FF" stop-opacity="0.58"/>
    </linearGradient>

    <!-- Official Tessella emblem gradients -->
    <linearGradient id="emblemTopTile" x1="54" y1="30" x2="54" y2="42" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#38E1FF" stop-opacity="0.96"/>
      <stop offset="100%" stop-color="#5AB8FF" stop-opacity="0.65"/>
    </linearGradient>
    <linearGradient id="emblemHexRim" x1="30" y1="30" x2="78" y2="78" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#8DF7FF"/>
      <stop offset="100%" stop-color="#5AB8FF"/>
    </linearGradient>

    <!-- Title text gradient -->
    <linearGradient id="titleGrad" x1="0%" y1="0%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FFFFFF"/>
      <stop offset="68%" stop-color="#E6FAFF"/>
      <stop offset="100%" stop-color="#9BEFFF"/>
    </linearGradient>

    <!-- Accent divider -->
    <linearGradient id="accentLine" x1="0%" y1="0%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#38E1FF" stop-opacity="0.95"/>
      <stop offset="55%" stop-color="#5AB8FF" stop-opacity="0.45"/>
      <stop offset="100%" stop-color="#38E1FF" stop-opacity="0"/>
    </linearGradient>

    <!-- Soft drop glow filter -->
    <filter id="cyanGlow" x="-30%" y="-30%" width="160%" height="160%">
      <feGaussianBlur stdDeviation="8" result="blur"/>
      <feMerge>
        <feMergeNode in="blur"/>
        <feMergeNode in="SourceGraphic"/>
      </feMerge>
    </filter>
    <filter id="cardShadow" x="-10%" y="-15%" width="120%" height="140%">
      <feDropShadow dx="0" dy="14" stdDeviation="20" flood-color="#000000" flood-opacity="0.55"/>
    </filter>
  </defs>

  <!-- Base gradient & radial atmosphere -->
  <rect width="{W}" height="{H}" fill="url(#bgGrad)"/>
  <rect width="{W}" height="{H}" fill="url(#glowLeft)"/>
  <rect width="{W}" height="{H}" fill="url(#glowRight)"/>

  <!-- Geometric Tessellation Mesh -->
  <g id="mesh">
    {polys}
    {lines}
    {nodes}
  </g>

  <!-- Vignette edges -->
  <rect width="{W}" height="{H}" fill="none" stroke="#38E1FF" stroke-opacity="0.14" stroke-width="2"/>

  <!-- Central Liquid Glass Panel -->
  <g filter="url(#cardShadow)">
    <rect x="112" y="64" width="1376" height="322" rx="28" fill="url(#glassFill)"/>
    <rect x="112" y="64" width="1376" height="322" rx="28" fill="url(#glassSheen)"/>
    <rect x="112" y="64" width="1376" height="322" rx="28" fill="none" stroke="url(#glassRim)" stroke-width="1.8"/>
    <!-- Subtle inner top highlight line -->
    <line x1="156" y1="65.5" x2="1444" y2="65.5" stroke="#DDFCFF" stroke-opacity="0.35" stroke-width="1.2"/>
  </g>

  <!-- Official Tessella Icon Emblem (left side of glass panel) -->
  <g transform="translate(182, 87) scale(2.55)">
    <!-- Soft outer glow behind hexagon -->
    <circle cx="54" cy="54" r="30" fill="#38E1FF" fill-opacity="0.12" filter="url(#cyanGlow)"/>
    <!-- Three frosted glass rhombi -->
    <path d="M54,30 L74.78,42 L54,54 L33.22,42 Z" fill="#FFFFFF" fill-opacity="0.24"/>
    <path d="M33.22,42 L54,54 L54,78 L33.22,66 Z" fill="#9FF5EC" fill-opacity="0.15"/>
    <path d="M74.78,42 L74.78,66 L54,78 L54,54 Z" fill="#38E1FF" fill-opacity="0.10"/>
    <!-- Illuminated top tessera -->
    <path d="M54,30 L64.39,36 L54,42 L43.61,36 Z" fill="url(#emblemTopTile)"/>
    <!-- Equilateral inner lattice -->
    <path d="M54,54 L54,30 M54,54 L74.78,66 M54,54 L33.22,66 M54,42 L64.39,36 M64.39,36 L64.39,48 M64.39,48 L54,42 M64.39,48 L74.78,54 M74.78,54 L64.39,60 M64.39,60 L64.39,48 M64.39,60 L64.39,72 M64.39,72 L54,66 M54,66 L64.39,60 M54,66 L43.61,72 M43.61,72 L43.61,60 M43.61,60 L54,66 M43.61,60 L33.22,54 M33.22,54 L43.61,48 M43.61,48 L43.61,60 M43.61,48 L43.61,36 M43.61,36 L54,42 M54,42 L43.61,48"
          fill="none" stroke="#38E1FF" stroke-opacity="0.62" stroke-width="0.75" stroke-linecap="round"/>
    <!-- Outer hexagonal halo & sharp rim -->
    <path d="M54,30 L74.78,42 L74.78,66 L54,78 L33.22,66 L33.22,42 Z"
          fill="none" stroke="#38E1FF" stroke-opacity="0.26" stroke-width="4.2" stroke-linejoin="round"/>
    <path d="M54,30 L74.78,42 L74.78,66 L54,78 L33.22,66 L33.22,42 Z"
          fill="none" stroke="url(#emblemHexRim)" stroke-width="1.65" stroke-linejoin="round"/>
    <!-- Central isometric axes -->
    <path d="M54,54 L74.78,42 M54,54 L33.22,42 M54,54 L54,78"
          fill="none" stroke="#38E1FF" stroke-opacity="0.30" stroke-width="3.2" stroke-linecap="round"/>
    <path d="M54,54 L74.78,42 M54,54 L33.22,42 M54,54 L54,78"
          fill="none" stroke="#E0FCFF" stroke-width="1.35" stroke-linecap="round"/>
    <!-- Luminous core -->
    <circle cx="54" cy="54" r="4.3" fill="#38E1FF" fill-opacity="0.38"/>
    <circle cx="54" cy="54" r="1.95" fill="#FFFFFF"/>
  </g>

  <!-- Vertical glass separator -->
  <line x1="472" y1="118" x2="472" y2="332" stroke="#38E1FF" stroke-opacity="0.24" stroke-width="1.2"/>

  <!-- Typography block -->
  <g transform="translate(520, 0)">
    <!-- Eyebrow tag -->
    <rect x="0" y="104" width="248" height="30" rx="15" fill="#38E1FF" fill-opacity="0.12" stroke="#38E1FF" stroke-opacity="0.45" stroke-width="1"/>
    <text x="124" y="124" text-anchor="middle"
          font-family="DejaVu Sans, Liberation Sans, Inter, Segoe UI, Arial, sans-serif"
          font-size="13" font-weight="700" letter-spacing="2.2" fill="#7FF0FF">OPEN-SOURCE ENGINE</text>

    <!-- Main wordmark -->
    <text x="0" y="218"
          font-family="DejaVu Sans, Liberation Sans, Inter, Segoe UI, Arial, sans-serif"
          font-size="88" font-weight="800" letter-spacing="11" fill="url(#titleGrad)">TESSELLA</text>

    <!-- Luminous horizontal rule -->
    <rect x="2" y="238" width="738" height="2.4" rx="1.2" fill="url(#accentLine)"/>

    <!-- Technical subtitle -->
    <text x="2" y="280"
          font-family="DejaVu Sans, Liberation Sans, Inter, Segoe UI, Arial, sans-serif"
          font-size="25.5" font-weight="500" letter-spacing="0.4" fill="#CBE4F5">ARMv7 to ARM64 Android Game Container &amp; Recompiler</text>

    <!-- Technical feature pills -->
    <g transform="translate(0, 306)" font-family="DejaVu Sans Mono, Liberation Mono, monospace" font-size="13" font-weight="600" fill="#8CC5E3">
      <rect x="0" y="0" width="194" height="32" rx="8" fill="#0B1829" fill-opacity="0.88" stroke="#38E1FF" stroke-opacity="0.32" stroke-width="1"/>
      <text x="97" y="21" text-anchor="middle" fill="#A6F3FF">JIT / HYBRID / AOT</text>

      <rect x="208" y="0" width="184" height="32" rx="8" fill="#0B1829" fill-opacity="0.88" stroke="#38E1FF" stroke-opacity="0.32" stroke-width="1"/>
      <text x="300" y="21" text-anchor="middle" fill="#A6F3FF">C++20 HLE / GLES</text>

      <rect x="406" y="0" width="174" height="32" rx="8" fill="#0B1829" fill-opacity="0.88" stroke="#38E1FF" stroke-opacity="0.32" stroke-width="1"/>
      <text x="493" y="21" text-anchor="middle" fill="#A6F3FF">ANDROID 10 - 17</text>

      <rect x="594" y="0" width="146" height="32" rx="8" fill="#0B1829" fill-opacity="0.88" stroke="#38E1FF" stroke-opacity="0.32" stroke-width="1"/>
      <text x="667" y="21" text-anchor="middle" fill="#A6F3FF">16 KB PAGES</text>
    </g>
  </g>
</svg>
'''


def main():
    os.makedirs(ASSETS_DIR, exist_ok=True)
    with open(SVG_PATH, "w", encoding="utf-8") as f:
        f.write(build_svg())
    subprocess.run(
        ["rsvg-convert", "-w", str(W), "-h", str(H), "-o", PNG_PATH, SVG_PATH],
        check=True,
    )
    print(f"Generated {SVG_PATH} ({os.path.getsize(SVG_PATH)} bytes)")
    print(f"Generated {PNG_PATH} ({os.path.getsize(PNG_PATH)} bytes)")


if __name__ == "__main__":
    main()
