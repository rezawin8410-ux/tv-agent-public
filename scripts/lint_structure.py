#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Cheap but strict structural check for the Java sources: strips comments and string/char
literals, then verifies brace/paren/bracket balance and that every method body closes.
Catches edit-tool corruption (swallowed blocks, unbalanced braces) before spending a CI run.

  python3 scripts/lint_structure.py [dir]
"""
import os
import re
import sys


def strip(src):
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
            q = c
            i += 1
            while i < n:
                if src[i] == "\\":
                    i += 2
                    continue
                if src[i] == q:
                    i += 1
                    break
                i += 1
            out.append("''" if q == "'" else '""')
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
        os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src")
    bad = 0
    for dirpath, _dirs, files in os.walk(root):
        for f in sorted(files):
            if not f.endswith(".java"):
                continue
            p = os.path.join(dirpath, f)
            raw = open(p, encoding="utf-8").read()
            s = strip(raw)
            counts = {ch: s.count(ch) for ch in "{}()[]"}
            pairs = [("{", "}"), ("(", ")"), ("[", "]")]
            errs = []
            for a, b in pairs:
                if counts[a] != counts[b]:
                    errs.append("%s=%d %s=%d" % (a, counts[a], b, counts[b]))
            # running depth must never go negative
            depth = 0
            mindepth = 0
            for ch in s:
                if ch == "{":
                    depth += 1
                elif ch == "}":
                    depth -= 1
                    mindepth = min(mindepth, depth)
            if depth != 0:
                errs.append("final brace depth=%d" % depth)
            if mindepth < 0:
                errs.append("brace depth went negative (%d)" % mindepth)
            # every type declaration should be at depth 0 by EOF
            status = "OK  " if not errs else "BAD "
            if errs:
                bad += 1
            print("%s %-28s %s" % (status, f, "; ".join(errs) if errs else
                                   "%d braces, %d parens balanced" % (counts["{"], counts["("])))
    print("== %d file(s) with structural problems" % bad)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
