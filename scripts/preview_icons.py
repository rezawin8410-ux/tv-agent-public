#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Render the icon set as an HTML/SVG sheet so the geometry can be eyeballed
before it is baked into the APK. Run: python3 scripts/preview_icons.py -> build/icons.html
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_icons import ICONS  # noqa

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "build", "icons.html")

CELL = """<div class="cell"><svg viewBox="0 0 24 24" width="34" height="34">{paths}</svg><span>{name}</span></div>"""


def svg(paths):
    out = []
    for kind, d in paths:
        if kind == "s":
            out.append('<path d="%s" fill="none" stroke="currentColor" stroke-width="1.9" '
                       'stroke-linecap="round" stroke-linejoin="round"/>' % d)
        else:
            out.append('<path d="%s" fill="currentColor"/>' % d)
    return "".join(out)


def main():
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    cells = "\n".join(CELL.format(paths=svg(ICONS[n]), name=n) for n in sorted(ICONS))
    html = """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>TV Agent icons</title>
<style>
 body{background:#0B0E14;color:#E6E9EF;font-family:Roboto,sans-serif;margin:0;padding:18px}
 h1{font-size:16px;font-weight:600;color:#8B93A7;letter-spacing:.4px}
 .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(96px,1fr));gap:10px}
 .cell{background:#131722;border:1px solid #232838;border-radius:12px;padding:12px 6px;
       display:flex;flex-direction:column;align-items:center;gap:8px;color:#4C8DFF}
 .cell span{font-size:10px;color:#8B93A7;font-family:monospace}
 .cell:nth-child(5n){color:#26A69A}.cell:nth-child(7n){color:#FFB300}
</style></head><body>
<h1>TV Agent — stroke icon set (%d)</h1>
<div class="grid">
%s
</div></body></html>""" % (len(ICONS), cells)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(html)
    print("wrote", os.path.normpath(OUT), len(html), "bytes")


if __name__ == "__main__":
    main()
