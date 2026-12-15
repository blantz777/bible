#!/bin/bash
# Starts the Bible app in the foreground (launchd supervises it:
# deploy/com.lantz.bible.plist). Runs the jar next to this script (deployed: ~/ai-env/bible)
# or build/libs (dev).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$(ls -1 "$DIR"/bible-*.jar "$DIR"/build/libs/bible-*.jar 2>/dev/null | head -1 || true)"
[[ -n "$JAR" ]] || { echo "No bible jar next to $DIR or in build/libs" >&2; exit 1; }
mkdir -p "$DIR/logs"
[[ -e "$DIR/logs/bible.log" ]] && mv "$DIR/logs/bible.log" "$DIR/logs/bible.log.last"
exec java -jar "$JAR" "$@" >"$DIR/logs/bible.log" 2>&1 </dev/null
