#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build the UI preview: inject the REAL icon geometry (from scripts/gen_icons.py)
into build/ui-preview.html so what you see is exactly what ships in the APK.

  python3 scripts/preview_ui.py   ->  build/ui-preview.html (icons substituted)
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from gen_icons import ICONS  # noqa

HTML = os.path.join(HERE, "..", "build", "ui-preview.html")


def svg(name, size=20):
    paths = []
    for kind, d in ICONS[name]:
        if kind == "s":
            paths.append('<path d="%s" fill="none" stroke="currentColor" stroke-width="1.9" '
                         'stroke-linecap="round" stroke-linejoin="round"/>' % d)
        else:
            paths.append('<path d="%s" fill="currentColor"/>' % d)
    return ('<svg viewBox="0 0 24 24" width="%d" height="%d" aria-hidden="true">%s</svg>'
            % (size, size, "".join(paths)))


def main():
    src = open(HTML, encoding="utf-8").read()
    alias = {
        "IC_BACK": "back", "IC_FWD": "forward", "IC_RELOAD": "reload", "IC_TABS": "tabs",
        "IC_MENU": "menu", "IC_LOCK": "lock", "IC_CLOSE": "close", "IC_PLUS": "plus",
        "IC_EYEOFF": "eyeoff", "IC_SEARCH": "search", "IC_DESKTOP": "desktop", "IC_MOON": "moon",
        "IC_BOLT": "bolt", "IC_POWER": "power", "IC_BELL": "notification",
    }
    n = 0
    for tok, name in alias.items():
        pat = "__%s__" % tok
        if pat in src:
            src = src.replace(pat, svg(name))
            n += src.count(svg(name))
    missing = re.findall(r"__[A-Z_]+__", src)
    open(HTML, "w", encoding="utf-8").write(src)
    print("substituted %d placeholder kinds; unresolved tokens: %s" % (len(alias), missing or "none"))


if __name__ == "__main__":
    main()
