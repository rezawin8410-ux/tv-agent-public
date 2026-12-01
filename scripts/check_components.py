#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: every component declared in AndroidManifest.xml must exist in the COMPILED
binary manifest, resolved to its fully-qualified class name.

Why this exists: the compiled manifest stores android:name in RELATIVE form
(".MainActivity"), so grepping aapt2's text dump for "app.tvagent.MainActivity" can never
match — that false negative failed three CI runs before this script replaced it.

  python3 check_components.py <apk> [Tag=Class ...]
  exit 0 = all present, 1 = something missing, 2 = usage/parse error
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import axml  # noqa

DEFAULT = [
    ("application", "App"),
    ("activity", "MainActivity"),
    ("service", "BridgeService"),
    ("receiver", "BridgeToggleReceiver"),
    ("service", "AgentA11y"),
]


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    apk = sys.argv[1]
    want = []
    for spec in sys.argv[2:]:
        if ":" not in spec:
            print("FAIL bad spec %r (expected Tag:Class)" % spec)
            sys.exit(2)
        tag, cls = spec.split(":", 1)
        want.append((tag, cls))
    if not want:
        want = DEFAULT

    data = axml.manifest_blob(apk)
    strings, utf8, _ = axml.read_pool(data)
    els = axml.elements(data)

    pkg = None
    for name, attrs in els:
        if name == "manifest":
            pkg = attrs.get("package")
            break
    if not pkg:
        print("FAIL could not read the package attribute from the compiled manifest")
        sys.exit(1)

    seen = set()
    for name, attrs in els:
        n = attrs.get("name")
        if not n:
            continue
        seen.add((name, (pkg + n) if n.startswith(".") else n))

    print("   package=%s | pool %d strings | encoding %s | %d named elements"
          % (pkg, len(strings), "UTF-8" if utf8 else "UTF-16", len(seen)))
    bad = 0
    for tag, cls in want:
        fq = pkg + "." + cls if not cls.startswith(pkg) else cls
        hit = (tag, fq) in seen
        print("%-5s <%s> %s" % ("OK" if hit else "FAIL", tag, fq))
        if not hit:
            bad += 1
    print("== COMPONENTS %s" % ("PASS" if bad == 0 else "FAIL (%d missing)" % bad))
    sys.exit(0 if bad == 0 else 1)


if __name__ == "__main__":
    main()
