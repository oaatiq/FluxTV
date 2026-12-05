#!/usr/bin/env bash
# The desktop spike of port-study/README.md: compiles FluxTV's own sources for a desktop JVM, runs the
# app's unit tests there (with the Xtream ones signing in to tools/mock_xtream_server.py, as in app/),
# then draws two of its screens with Compose for Desktop into ui-desktop/build/showcase/.
# Needs a JDK 17 or newer and python3; no Android SDK.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; repo="$here/../.."
panels=()
for spec in "18080:" "18081:--status Expired" "18082:--status Banned" "18083:--legacy-urls"; do
  port="${spec%%:*}"; flags="${spec#*:}"
  # shellcheck disable=SC2086
  python3 "$repo/tools/mock_xtream_server.py" --port "$port" $flags > /dev/null 2>&1 & panels+=($!)
done
trap 'kill "${panels[@]}" 2>/dev/null || true' EXIT
for _ in $(seq 1 50); do curl -s -o /dev/null http://127.0.0.1:18083/ && break; sleep 0.1; done

export XTREAM_MOCK_URL=http://127.0.0.1:18080 XTREAM_MOCK_EXPIRED_URL=http://127.0.0.1:18081 \
       XTREAM_MOCK_BANNED_URL=http://127.0.0.1:18082 XTREAM_MOCK_LEGACY_URL=http://127.0.0.1:18083
bash "$repo/gradlew" -p "$here" --rerun-tasks test :ui-desktop:test :ui-desktop:renderShowcase

python3 - "$here" <<'PY'
import glob, sys, xml.etree.ElementTree as ET
for module, path in (("core", "build"), ("ui-desktop", "ui-desktop/build")):
    t = f = s = 0
    for p in glob.glob(f"{sys.argv[1]}/{path}/test-results/test/*.xml"):
        r = ET.parse(p).getroot(); t += int(r.get("tests")); s += int(r.get("skipped"))
        f += int(r.get("failures")) + int(r.get("errors"))
    print(f"{module:11s} {t} of the app's tests ran on the desktop JVM: {t - f - s} passed, {f} failed, {s} skipped")
PY
