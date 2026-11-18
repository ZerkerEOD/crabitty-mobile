#!/usr/bin/env bash
# Licence check of the Gradle graph (mobile.md 19.6): lists the licence of every module on
# the release runtime class paths (what ships in the app) from its POM in the Gradle cache,
# following parent POMs, and fails on a GPL-family licence (GPL, LGPL, AGPL). JNA is dual
# licensed (LGPL-2.1 or Apache-2.0); its Apache-2.0 election (ADR 0116) is recorded, not
# failed. Offline; needs JDK 21 (JAVA_HOME) and the Android SDK (ANDROID_HOME).
# Exit: 0 all resolved and none GPL-family; 1 a GPL-family licence; 2 incomplete (a
# dependency or a POM is not in the cache: owner item O6).
# Gradle does not keep the POMs of modules it resolved through Gradle module metadata (all of
# Google's Maven repository), so the POMs are requested explicitly. They are not cached on
# this machine (2026-11-18): the O6 fetch should run this script once with
# LICENCE_CHECK_ONLINE=1 (drops --offline) so the POMs are fetched with the artifacts. That
# switch is for the owner-approved fetch only; every other run is offline.
set -euo pipefail
. "$(dirname "$0")/lib.sh"
gradle_home=${GRADLE_USER_HOME:-$HOME/.gradle}
offline=(--offline)
[ "${LICENCE_CHECK_ONLINE:-0}" = 1 ] && offline=()
list=$(cd "$ROOT/android" && ./gradlew "${offline[@]}" --no-daemon -q \
    --init-script "$ROOT/scripts/gradle/resolved-modules.init.gradle" listResolvedModules)
GRADLE_HOME_DIR="$gradle_home" python3 -I -c '
import os, re, sys, glob
import xml.etree.ElementTree as ET
cache = os.path.join(os.environ["GRADLE_HOME_DIR"], "caches", "modules-2", "files-2.1")
gpl = re.compile(r"(^|[^A-Za-z])(A?GPL|LGPL|GNU (Affero |Lesser |Library )?General Public)", re.I)
elected = {"net.java.dev.jna": "Apache-2.0 (election, ADR 0116)"}

def parse(path):
    try:
        return ET.parse(path).getroot()
    except (ET.ParseError, OSError):
        return None

def pom(g, a, v):
    # Parent POMs: looked up in the cache (they are not modules on the class path).
    hits = glob.glob(os.path.join(cache, g, a, v, "*", f"{a}-{v}.pom"))
    return parse(hits[0]) if hits else None

def strip(root):
    for e in root.iter():
        if isinstance(e.tag, str) and "}" in e.tag:
            e.tag = e.tag.split("}", 1)[1]
    return root

def licences(g, a, v, depth=0, root=None):
    if root is None:
        root = pom(g, a, v)
    if root is None or depth > 8:
        return None
    root = strip(root)
    names = [ (l.findtext("name") or l.findtext("url") or "").strip() for l in root.findall("./licenses/license") ]
    names = [n for n in names if n]
    if names:
        return names
    p = root.find("./parent")
    if p is not None:
        return licences(p.findtext("groupId"), p.findtext("artifactId"), p.findtext("version"), depth + 1)
    return []

modules = {}
for l in sys.stdin.read().splitlines():
    if l.startswith("MODULE "):
        _, gav, path = l.split(" ", 2)
        modules[gav] = path
bad = []
missing = 0
for m in sorted(modules):
    g, a, v = m.split(":")
    root = parse(modules[m]) if modules[m] != "-" else None
    names = licences(g, a, v, root=root) if root is not None else None
    if names is None:
        missing += 1
        shown = "POM (or its parent) NOT IN CACHE"
    elif not names:
        shown = "NO LICENCE IN POM"
    else:
        shown = "; ".join(names)
        if g in elected:
            shown += " -> " + elected[g]
        elif any(gpl.search(n) for n in names):
            bad.append(m)
            shown += "  <-- GPL family"
    print(f"{m}\t{shown}")
print(f"{len(modules)} modules, {missing} without a cached POM")
sys.exit(1 if bad else (3 if missing else 0))
' <<<"$list" || rc=$?
case "${rc:-0}" in
    0) ;;
    3) incomplete=1 ;;
    *) echo "GPL-family licence on a release class path"; exit 1 ;;
esac
unresolved=$(grep '^UNRESOLVED ' <<<"$list" | sort -u || true)
[ -n "$unresolved" ] && echo "$unresolved"
if [ -n "$unresolved" ] || [ "${incomplete:-0}" = 1 ]; then
    echo "incomplete: dependencies or POMs are not in the Gradle cache (owner item O6)"
    exit 2
fi
echo "licence check ok"
