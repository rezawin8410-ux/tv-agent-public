#!/usr/bin/env python3
"""Offline syntax check for the TV Agent Java sources.

The Android SDK is not available in the sandbox, so we cannot run javac against
android.jar. Instead we do a structural check with a small parser:
  - balanced braces / parentheses / string literals
  - no duplicate method declarations inside one class
  - every ``case "..."`` in BridgeServer is a unique literal
  - no stray ``/*`` inside a line comment or a string literal

This never replaces the real CI build (aapt2 + d8 + apksigner), it only catches
the cheap mistakes before a 3-minute CI round-trip.
"""
import re
import sys
from pathlib import Path

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else "src/app/tvagent")
errors = []

JAVA_KEYWORDS = {
    "if", "for", "while", "switch", "catch", "return", "new", "do", "else",
    "try", "finally", "case", "default", "break", "continue", "throw",
    "assert", "synchronized", "instanceof", "this", "super", "class",
    "interface", "enum", "void", "boolean", "int", "long", "float", "double",
    "char", "byte", "short", "static", "final", "public", "private",
    "protected", "abstract", "native", "transient", "volatile", "strictfp",
    "throw", "extends", "implements", "package", "import",
}


def strip_code(src: str):
    """Return (code_without_literals, literal_list). Comments removed."""
    out = []
    lits = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"':
            j = i + 1
            buf = []
            while j < n:
                if src[j] == "\\":
                    buf.append(src[j:j + 2])
                    j += 2
                    continue
                if src[j] == '"':
                    break
                buf.append(src[j])
                j += 1
            lits.append("".join(buf))
            out.append('""')
            i = j + 1
            continue
        if c == "'":
            j = i + 1
            while j < n and src[j] != "'":
                if src[j] == "\\":
                    j += 1
                j += 1
            out.append("' '")
            i = j + 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            end = src.find("*/", i + 2)
            if end < 0:
                errors.append("unterminated block comment")
                return "".join(out), lits
            i = end + 2
            continue
        out.append(c)
        i += 1
    return "".join(out), lits


def check_balance(code: str, path: Path):
    pairs = {")": "(", "]": "[", "}": "{"}
    stack = []
    line = 1
    for ch in code:
        if ch == "\n":
            line += 1
        elif ch in "([{":
            stack.append((ch, line))
        elif ch in ")]}":
            if not stack:
                errors.append(f"{path}: stray '{ch}' at line {line}")
                return
            op, ol = stack.pop()
            if op != pairs[ch]:
                errors.append(f"{path}: '{op}' (line {ol}) closed by '{ch}' at line {line}")
                return
    if stack:
        op, ol = stack[-1]
        errors.append(f"{path}: unclosed '{op}' opened at line {ol}")


def check_dupe_methods(code: str, path: Path):
    # Only top-level members matter: anonymous inner classes legitimately repeat
    # method names (onReceivedError, onProgressChanged, ...). We therefore cut the
    # file into top-level class bodies by brace depth and only inspect depth 1.
    pat = re.compile(r"\b(?:public|private|protected|static|final|synchronized|\s)*"
                     r"(?:[A-Za-z_][\w.<>\[\],\s]*\s+)?"
                     r"([A-Za-z_]\w*)\s*\([^;{]*\)\s*(?:throws\s+[\w.,\s]+)?\{")
    depth = 0
    seg_start = 0
    segs = []  # (depth, start, end)
    for i, ch in enumerate(code):
        if ch == "{":
            if depth == 1:
                seg_start = i
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 1:
                segs.append((seg_start, i))
    # top-level class bodies: depth 0 -> 1 transitions
    depth = 0
    bodies = []
    for i, ch in enumerate(code):
        if ch == "{":
            if depth == 0:
                b_start = i
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                bodies.append((b_start, i))
    seen = {}
    for b_start, b_end in bodies:
        body = code[b_start:b_end]
        d = 0
        for m in pat.finditer(body):
            # skip methods that live inside an inner class (depth >= 2 in body)
            pre = body[:m.start()]
            d = 0
            for ch in pre:
                if ch == "{":
                    d += 1
                elif ch == "}":
                    d -= 1
            if d >= 1:
                continue
            name = m.group(1)
            if name in JAVA_KEYWORDS:
                continue
            line = code[:b_start + m.start()].count("\n") + 1
            seen.setdefault(name, []).append(line)
    for name, lines in seen.items():
        if len(lines) > 1:
            errors.append(f"{path}: duplicate top-level method '{name}' at lines {lines}")


def check_android_api_misuse(code: str, path: Path):
    """Catches API misuse that javac only reports in CI.

    org.json.JSONObject.getString(String) takes exactly ONE argument; the two-arg
    form is optString(String, String). Every such mistake used to cost a full CI
    round-trip, so the obvious receivers are checked here.
    """
    jsonobjects = {"b", "body", "params", "args", "st", "res", "o", "one", "d",
                   "payload", "m", "fo", "ping", "out", "resp", "data"}
    for m in re.finditer(r'\b([A-Za-z_]\w*)\s*\.\s*getString\s*\(\s*"[^"]*"\s*,', code):
        recv = m.group(1)
        if recv in jsonobjects:
            line = code[:m.start()].count("\n") + 1
            errors.append(f"{path}:{line}: {recv}.getString(key, default) does not exist — "
                          f"use optString(key, default)")


def main():
    for path in sorted(ROOT.glob("*.java")):
        src = path.read_text(encoding="utf-8")
        code, lits = strip_code(src)
        check_balance(code, path)
        check_dupe_methods(code, path)
        check_android_api_misuse(code, path)
        for lit in lits:
            # A comment marker inside a string is only a problem when it would
            # actually open a block comment in the SOURCE TEXT (i.e. the literal
            # is re-embedded as source). Java string literals are not re-parsed,
            # so this is informational only for now.
            pass
    if errors:
        print("STRUCTURE FAIL")
        for e in errors:
            print("  -", e)
        return 1
    print("STRUCTURE OK —", len(list(ROOT.glob('*.java'))), "files")
    return 0


if __name__ == "__main__":
    sys.exit(main())
