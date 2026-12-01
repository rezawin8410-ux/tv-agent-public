#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generate the stroke-based vector icon set for TV Agent (24x24 viewport).

Every icon is authored from exact geometry (lines/arcs/circles), not copied from a
material font, so they render identically on any density and can be tinted at runtime.
Run:  python3 scripts/gen_icons.py   ->  res/drawable/ic_<name>.xml
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "res", "drawable")

HEAD = '<?xml version="1.0" encoding="utf-8"?>\n' \
       '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n' \
       '    android:width="24dp" android:height="24dp"\n' \
       '    android:viewportWidth="24" android:viewportHeight="24">\n'

FOOT = '</vector>\n'

# name -> list of (kind, d) ; kind: s=stroke(round caps/joins), f=fill
ICONS = {
    "back": [("s", "M15.5,4.5 L8,12 L15.5,19.5")],
    "forward": [("s", "M8.5,4.5 L16,12 L8.5,19.5")],
    "reload": [("s", "M20,12 A8,8 0 1 1 17.2,6.1"), ("s", "M20,3.2 L20,8.2 L15,8.2")],
    "tabs": [("s", "M5,4.5 h14 a1.5,1.5 0 0 1 1.5,1.5 v12 a1.5,1.5 0 0 1 -1.5,1.5 h-14 a1.5,1.5 0 0 1 -1.5,-1.5 v-12 a1.5,1.5 0 0 1 1.5,-1.5 z"), ("s", "M9,4.5 v15")],
    "menu": [("f", "M12,4.6 a1.9,1.9 0 1 0 0.01,0 z"), ("f", "M12,10.1 a1.9,1.9 0 1 0 0.01,0 z"), ("f", "M12,15.6 a1.9,1.9 0 1 0 0.01,0 z")],
    "close": [("s", "M6.2,6.2 L17.8,17.8"), ("s", "M17.8,6.2 L6.2,17.8")],
    "plus": [("s", "M12,5 L12,19"), ("s", "M5,12 L19,12")],
    "check": [("s", "M4.8,12.6 L9.6,17.6 L19.2,6.6")],
    "eyeoff": [("s", "M3.2,12 C6.4,6.8 17.6,6.8 20.8,12 C17.6,17.2 6.4,17.2 3.2,12 z"), ("s", "M12,10.4 a1.6,1.6 0 1 0 0.01,0 z"), ("s", "M4.5,20 L19.5,4")],
    "lock": [("s", "M6.2,10.8 h11.6 v9.2 h-11.6 z"), ("s", "M8.8,10.8 V8.2 a3.2,3.2 0 0 1 6.4,0 v2.6")],
    "shield": [("s", "M12,3.2 L20,6 v6.2 c0,4.6 -3.4,7.2 -8,8.8 c-4.6,-1.6 -8,-4.2 -8,-8.8 V6 z"), ("s", "M8.8,12 L11.2,14.4 L15.4,9.8")],
    "warn": [("s", "M12,3.6 L21.4,19.6 H2.6 z"), ("s", "M12,9.6 v4.4"), ("f", "M12,16.6 a1.1,1.1 0 1 0 0.01,0 z")],
    "star": [("s", "M12,3.4 l2.7,5.4 5.9,0.9 -4.3,4.1 1,5.9 -5.3,-2.8 -5.3,2.8 1,-5.9 -4.3,-4.1 5.9,-0.9 z")],
    "trash": [("s", "M3.8,6.8 h16.4"), ("s", "M9,6.8 V4.2 h6 v2.6"), ("s", "M6.4,6.8 l1,13.4 h9.2 l1,-13.4"), ("s", "M10,10.6 v6.2"), ("s", "M14,10.6 v6.2")],
    "share": [("s", "M6.4,10.4 a2.6,2.6 0 1 0 0.01,0 z"), ("s", "M17.6,4.4 a2.6,2.6 0 1 0 0.01,0 z"), ("s", "M17.6,19.6 a2.6,2.6 0 1 0 0.01,0 z"), ("s", "M8.8,9 L15.2,5.8"), ("s", "M8.8,15 L15.2,18.2")],
    "copy": [("s", "M8.6,8.6 h11.2 v11.2 h-11.2 z"), ("s", "M5,15.4 V5 h10.4")],
    "desktop": [("s", "M2.8,5 h18.4 v11 h-18.4 z"), ("s", "M8.6,19.8 h6.8"), ("s", "M12,16 v3.8")],
    "moon": [("s", "M20.4,14.6 A8.8,8.8 0 1 1 9.4,3.6 A7,7 0 0 0 20.4,14.6 z")],
    "search": [("s", "M10.8,4.6 a6.2,6.2 0 1 0 0.01,0 z"), ("s", "M15.4,15.4 L20.4,20.4")],
    "power": [("s", "M12,3.2 v8.4"), ("s", "M7.2,6.6 a7,7 0 1 0 9.6,0")],
    "swap": [("s", "M6.6,8.4 h10.8 l-3.2,-3.2"), ("s", "M17.4,15.6 H6.6 l3.2,3.2")],
    "download": [("s", "M12,3.8 v10.4"), ("s", "M7.8,10.4 L12,14.6 L16.2,10.4"), ("s", "M4.6,19.6 h14.8")],
    "chart": [("s", "M4,20 h16"), ("s", "M7,20 V12.4"), ("s", "M12,20 V4.6"), ("s", "M17,20 V15.2")],
    "layout": [("s", "M3.6,4.8 h16.8 v14.4 h-16.8 z"), ("s", "M3.6,12 h16.8")],
    "sliders": [("s", "M4,8 h16"), ("s", "M4,16 h16"), ("f", "M9.4,8 a2.2,2.2 0 1 0 0.01,0 z"), ("f", "M15,16 a2.2,2.2 0 1 0 0.01,0 z")],
    "link": [("s", "M10.4,13.6 L13.6,10.4"), ("s", "M12.4,7.6 L14,6 a3.6,3.6 0 0 1 5.1,5.1 L17.6,12.6"), ("s", "M11.6,16.4 L10,18 a3.6,3.6 0 0 1 -5.1,-5.1 L6.4,11.4")],
    "bolt": [("s", "M13.4,2.8 L6.2,13.2 h5.2 l-1,8 7.4,-10.6 h-5.4 z")],
    "info": [("s", "M12,3.4 a8.6,8.6 0 1 0 0.01,0 z"), ("s", "M12,11 v5.6"), ("f", "M12,7.6 a1.2,1.2 0 1 0 0.01,0 z")],
    "textsize": [("s", "M4.6,19 L10.4,5.4 L16.2,19"), ("s", "M6.8,14.4 h7.2"), ("s", "M18,19 v-5.6"), ("s", "M21,19 h-6")],
    "wifi": [("s", "M4.2,9.4 a11,11 0 0 1 15.6,0"), ("s", "M7.4,13 a7,7 0 0 1 9.2,0"), ("s", "M10.4,16.6 a3,3 0 0 1 3.2,0"), ("f", "M12,19.6 a1.3,1.3 0 1 0 0.01,0 z")],
    "pin": [("s", "M12,3.4 v8.2"), ("s", "M7.8,11.6 h8.4 l1.6,3.6 h-11.6 z"), ("s", "M12,15.2 v5.4")],
    "globe": [("s", "M12,3.2 a8.8,8.8 0 1 0 0.01,0 z"), ("s", "M3.4,12 h17.2"), ("s", "M12,3.2 c3,3.4 3,14.2 0,17.6 c-3,-3.4 -3,-14.2 0,-17.6 z")],
    "history": [("s", "M12,4.4 a7.6,7.6 0 1 1 -6.4,3.5"), ("s", "M4,4.2 v3.9 h3.9"), ("s", "M12,8.6 V12.4 L15,14.4")],
    "notification": [("s", "M6.4,10.4 a5.6,5.6 0 0 1 11.2,0 c0,4 1.6,5.4 1.6,5.4 H4.8 c0,0 1.6,-1.4 1.6,-5.4 z"), ("s", "M10,18.8 a2.1,2.1 0 0 0 4,0")],
    "bookmark": [("s", "M6.6,3.6 h10.8 v16.8 l-5.4,-4 -5.4,4 z")],
    "window": [("s", "M3.4,5.4 h17.2 v13.2 h-17.2 z"), ("s", "M3.4,9 h17.2"), ("f", "M6,7.2 a0.9,0.9 0 1 0 0.01,0 z"), ("f", "M8.8,7.2 a0.9,0.9 0 1 0 0.01,0 z")],
    "book": [("s", "M4.2,4.6 h6 a2.4,2.4 0 0 1 2.4,2.4 v12.4 a1.8,1.8 0 0 0 -1.8,-1.8 h-6.6 z"), ("s", "M19.8,4.6 h-6 a2.4,2.4 0 0 0 -2.4,2.4 v12.4 a1.8,1.8 0 0 1 1.8,-1.8 h6.6 z")],
}


def body(paths):
    out = []
    for kind, d in paths:
        if kind == "s":
            out.append('    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="1.9"\n'
                       '        android:strokeLineCap="round" android:strokeLineJoin="round"\n'
                       '        android:pathData="%s" />' % d)
        else:
            out.append('    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />' % d)
    return "\n".join(out)


def main():
    os.makedirs(OUT, exist_ok=True)
    n = 0
    for name, paths in ICONS.items():
        p = os.path.join(OUT, "ic_%s.xml" % name)
        with open(p, "w", encoding="utf-8") as f:
            f.write(HEAD + body(paths) + "\n" + FOOT)
        n += 1
    print("generated %d icons in %s" % (n, os.path.normpath(OUT)))


if __name__ == "__main__":
    main()
