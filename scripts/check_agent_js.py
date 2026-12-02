#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Integrity gate for assets/agent.js — the library injected into every page.

Why this is a separate file: an earlier version of this check lived inline in the
workflow YAML as a node -e script. The backslash escaping differs at each hop
(YAML -> bash -> node), so the regex silently matched nothing and the gate reported
all 19 TW methods as missing. Plain substring tests in Python remove that whole class
of failure. Keep the logic here, out of the YAML.

  python3 scripts/check_agent_js.py [path]
  exit 0 = healthy, 1 = broken
"""
import io
import os
import re
import sys

DEFAULT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "assets", "agent.js")

# Methods the Java bridge calls by name (BridgeServer.evalBody -> TW.*).
NEEDED = [
    "q", "all", "selOf", "setViewport", "center", "click", "tapCss", "type", "press",
    "intoView", "text", "elements", "wait", "find", "waitGone", "setDark",
    "readable", "backbone", "links", "tables", "collect",
    "readMode", "media", "textBlocks", "applyBlocks", "markTranslated",
]
# Event-channel prefixes MainActivity.jsBridge routes on.
CHANNELS = ["CONSOLE ", "NETFAIL", "TWNative.event"]


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT
    src = io.open(path, encoding="utf-8").read()
    bad = 0

    # 1) every TW method the bridge depends on must be assigned
    missing = [n for n in NEEDED if ("TW." + n + " =") not in src]
    if missing:
        print("FAIL missing TW methods: %s" % ", ".join(missing))
        bad += len(missing)
    else:
        print("OK  %d TW methods present" % len(NEEDED))

    # 2) exactly one export line — a duplicated tail means a swallowed edit left orphan code
    exports = src.count("window.TW = TW;")
    if exports != 1:
        print("FAIL expected 1 'window.TW = TW;' export, found %d" % exports)
        bad += 1
    else:
        print("OK  single TW export")

    # 3) the file must end with the outer IIFE closed — otherwise injection throws
    tail = src.rstrip()
    if not tail.endswith("})();"):
        print("FAIL file does not end with the closed IIFE (ends with %r)" % tail[-12:])
        bad += 1
    else:
        print("OK  IIFE closed at EOF")

    # 4) balanced top-level braces (cheap corruption detector)
    stripped = re.sub(r"/\*.*?\*/", "", src, flags=re.S)
    stripped = re.sub(r"//[^\n]*", "", stripped)
    stripped = re.sub(r"'(?:\\.|[^'\\])*'", "''", stripped)
    stripped = re.sub(r'"(?:\\.|[^"\\])*"', '""', stripped)
    ob, cb = stripped.count("{"), stripped.count("}")
    if ob != cb:
        print("FAIL brace imbalance: { =%d } =%d" % (ob, cb))
        bad += 1
    else:
        print("OK  %d brace pairs balanced" % ob)

    # 5) console/page-error channels must feed the bridge (GET /console)
    for ch in CHANNELS:
        if ch not in src:
            print("FAIL missing event channel %r" % ch)
            bad += 1
    if bad == 0:
        print("OK  event channels wired (console / netfail / TWNative.event)")

    # 6) the old single-level console.error hook must NOT still be present alongside
    #    the multi-level ring (it would double-report every error).
    if "var ce = console.error;" in src:
        print("FAIL legacy single-level console.error hook still present")
        bad += 1

    print("== AGENT.JS %s (%d bytes, %d lines, %d problems)"
          % ("HEALTHY" if bad == 0 else "BROKEN", len(src), src.count("\n") + 1, bad))
    sys.exit(0 if bad == 0 else 1)


if __name__ == "__main__":
    main()
