#!/usr/bin/env bash
# Post-build gate: refuse to publish an APK that is incomplete or mis-signed.
# Every check prints OK/FAIL and the whole output is captured to out/verify-report.txt
# by the workflow (uploaded as diagnostics even on failure).
set -uo pipefail
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
BT="$SDK/build-tools/${TV_BT_VER:-34.0.0}"
APK="$(ls out/*.apk 2>/dev/null | head -1)"
fail=0
say() { printf '%-5s %s\n' "$1" "$2"; }

if [ -z "$APK" ]; then echo "FAIL no APK in out/"; exit 4; fi
echo "== verify $APK ($(stat -c%s "$APK") bytes)"

"$BT/apksigner" verify --verbose "$APK" >/dev/null 2>&1 \
  && say OK "signature verifies (v1 + v2/v3)" || { say FAIL "apksigner verify"; fail=1; }

unzip -Z1 "$APK" | sort > build/entries.txt 2>/dev/null || true
echo "-- entries: $(wc -l < build/entries.txt)"
for e in AndroidManifest.xml classes.dex resources.arsc assets/agent.js assets/ais.json; do
  if grep -qx "$e" build/entries.txt; then say OK "entry $e"; else say FAIL "missing entry $e"; fail=1; fi
done

"$BT/aapt2" dump badging "$APK" > build/badging.txt 2>build/badging.err || true
echo "-- badging lines: $(wc -l < build/badging.txt) ; err: $(head -c 200 build/badging.err)"
grep -q "package: name='app.tvagent'" build/badging.txt && say OK "package app.tvagent" || { say FAIL "package name"; fail=1; }
grep -q "launchable-activity: name='app.tvagent.MainActivity'" build/badging.txt && say OK "launcher activity" || { say FAIL "launcher activity"; fail=1; }
grep -q "name='android.permission.INTERNET'" build/badging.txt && say OK "INTERNET permission" || { say FAIL "INTERNET permission"; fail=1; }
grep -q "application-label:" build/badging.txt && say OK "$(grep 'application-label:' build/badging.txt | head -1)" || say INFO "no application-label"
if grep -q "debuggable" build/badging.txt; then say FAIL "APK marked debuggable — must not ship"; fail=1; else say OK "not debuggable"; fi

# Component integrity. Grepping aapt2's xmltree text is format-dependent and unreliable,
# so the gate checks what actually matters, with two independent signals:
#   1) aapt2 badging proves the launcher activity + package (already checked above)
#   2) every declared class must exist in classes.dex — a component declared in the
#      manifest but missing/stripped from the dex is the failure mode that crashes at start.
NEED_CLASSES="App MainActivity BridgeServer BridgeService BridgeToggleReceiver AgentA11y Store L10n Pane Tab Theme McpBridge Favicon Endpoint Translate AiHub"
if [ -x "$BT/dexdump" ]; then
  rm -rf build/v && mkdir -p build/v
  unzip -o -q "$APK" classes.dex -d build/v 2>/dev/null || true
  "$BT/dexdump" -d build/v/classes.dex > build/dexdump.txt 2>/dev/null || true
  CLS=$(grep -c "Class descriptor" build/dexdump.txt)
  [ "$CLS" -ge 10 ] && say OK "dex class count=$CLS" || { say FAIL "dex class count=$CLS (expected >=10)"; fail=1; }
  MISS=""
  for c in $NEED_CLASSES; do
    grep -q "Lapp/tvagent/$c;" build/dexdump.txt || MISS="$MISS $c"
  done
  if [ -n "$MISS" ]; then say FAIL "classes missing from dex:$MISS"; fail=1
  else say OK "all $(echo $NEED_CLASSES | wc -w) declared classes present in dex"; fi
else
  say INFO "dexdump not available at $BT — component-in-dex gate skipped"
fi

# Component integrity — decoded from the compiled AXML by scripts/check_components.py.
# (See that file's header: aapt2's text dump stores android:name in RELATIVE form, so a
#  grep for the fully-qualified name can never match — that false negative failed 3 runs.)
python3 scripts/check_components.py "$APK" > build/components.txt 2>build/components.err
rc=$?
if [ -s build/components.err ]; then echo "-- component err: $(head -c 300 build/components.err)"; fi
cat build/components.txt
if [ "$rc" != 0 ]; then fail=1; fi

"$BT/aapt2" dump resources "$APK" > build/res.txt 2>build/res.err || true
echo "-- resource lines: $(wc -l < build/res.txt) ; err: $(head -c 200 build/res.err)"
grep -q "ic_launcher" build/res.txt && say OK "icon resource" || { say FAIL "icon resource missing"; fail=1; }
grep -q "a11y_label" build/res.txt && say OK "a11y label resource" || { say FAIL "a11y label resource missing"; fail=1; }

if [ "$fail" = 0 ]; then echo "== VERIFY PASS"; else echo "== VERIFY FAIL"; fi
exit "$fail"
