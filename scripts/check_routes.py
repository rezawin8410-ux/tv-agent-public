#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate for the bridge route table.

Every route the agent is told about in GET /help must actually exist in
BridgeServer.java, and every route documented in the source must be listed
here. A route that is documented but missing returns "unknown route" at
runtime — a silent lie in the API contract.

  python3 scripts/check_routes.py [dir]
"""
import os
import re
import sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src", "app", "tvagent")

# Routes that MUST exist (agent-facing contract).
REQUIRED = [
    "/ping", "/pair", "/help", "/state", "/config", "/tabs", "/history", "/bookmarks",
    "/goto", "/back", "/forward", "/reload", "/eval", "/batch", "/wait", "/waitgone",
    "/find", "/pagefind", "/tap", "/longpress", "/swipe", "/pinch", "/type", "/key",
    "/scroll", "/scrollTo", "/zoom", "/screenshot", "/dom", "/text", "/elements",
    "/cookies", "/setcookie", "/clear", "/console", "/events", "/netlog", "/diag",
    "/selftest", "/probe", "/metrics", "/readable", "/backbone", "/links", "/tables",
    "/collect", "/pdf", "/viewport", "/ua", "/dialog", "/httpauth",
    "/fingerprint", "/favicon", "/downloads", "/readmode", "/media", "/uitree",
    "/translate", "/translate/text", "/translate/page",
    "/soul", "/aihub", "/inject", "/backup", "/sniffer", "/snapshot",
    "/scripts", "/tts", "/perf",
    "/notes", "/files", "/readlater", "/rss", "/monitor", "/clipboard", "/notify", "/network", "/webapp",
    "/recipes", "/xhr", "/context", "/snippets", "/presets", "/ai", "/cli",
    "/stealth", "/transfer", "/upload", "/popup", "/a11y", "/macro", "/session", "/tg", "/insta", "/cache", "/mcp_config",
]

# Routes handled OUTSIDE the main switch (special transports).
SPECIAL = ["/mcp", "/stream"]


def main():
    bridge = os.path.join(ROOT, "BridgeServer.java")
    src = open(bridge, encoding="utf-8").read()
    cases = set(re.findall(r'case\s+"(/[a-zA-Z0-9_/-]*)"', src))
    # A few routes are handled by an if/else chain instead of a switch case.
    cases |= set(re.findall(r'r\.equals\("(/[a-zA-Z0-9_/-]*)"\)', src))
    bad = 0

    missing = [r for r in REQUIRED if r not in cases]
    if missing:
        print("FAIL routes missing from BridgeServer: %s" % ", ".join(missing))
        bad += len(missing)
    else:
        print("OK  %d required routes present" % len(REQUIRED))

    for sp in SPECIAL:
        if ('"%s"' % sp) not in src:
            print("FAIL special route %s not implemented" % sp)
            bad += 1
    if bad == 0:
        print("OK  special transports present: %s" % ", ".join(SPECIAL))

    # Every documented route (api.put("... /route")) must be a real case.
    documented = set()
    for m in re.finditer(r'api\.put\("(?:GET\|POST|POST|GET)\s+([/a-zA-Z0-9_| -]+)"', src):
        for part in m.group(1).split("|"):
            part = part.strip()
            part = part.split(" ")[0].split("?")[0]
            if part.startswith("/"):
                documented.add(part)
    undocumented = sorted(d for d in documented if d not in cases and d not in SPECIAL)
    if undocumented:
        print("FAIL documented but not implemented: %s" % ", ".join(undocumented))
        bad += len(undocumented)
    else:
        print("OK  %d documented routes all implemented" % len(documented))

    # MCP tools must map onto real routes.
    mcp = os.path.join(ROOT, "McpBridge.java")
    if os.path.exists(mcp):
        m = open(mcp, encoding="utf-8").read()
        targets = set(re.findall(r'new String\[\]\{ "(/[a-zA-Z0-9_-]*)"', m))
        broken = sorted(t for t in targets if t not in cases)
        if broken:
            print("FAIL MCP tools map to missing routes: %s" % ", ".join(broken))
            bad += len(broken)
        else:
            print("OK  %d MCP tool targets are real routes" % len(targets))
        names = re.findall(r'tool\("([a-z_]+)"', m)
        if len(names) != len(set(names)):
            print("FAIL duplicate MCP tool names")
            bad += 1
        else:
            print("OK  %d unique MCP tools" % len(names))

    print("== ROUTES %s (%d problems)" % ("OK" if bad == 0 else "BROKEN", bad))
    sys.exit(0 if bad == 0 else 1)


if __name__ == "__main__":
    main()