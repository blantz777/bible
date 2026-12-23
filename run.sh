#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Starts the Bible app in the foreground (launchd supervises it:
# deploy/net.blantz.bible.plist). Runs the jar next to this script (deployed: ~/ai-env/bible)
# or build/libs (dev).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$(ls -1 "$DIR"/bible-*.jar "$DIR"/build/libs/bible-*.jar 2>/dev/null | head -1 || true)"
[[ -n "$JAR" ]] || { echo "No bible jar next to $DIR or in build/libs" >&2; exit 1; }
mkdir -p "$DIR/logs"
[[ -e "$DIR/logs/bible.log" ]] && mv "$DIR/logs/bible.log" "$DIR/logs/bible.log.last"
# A ceiling on the heap: without one Java takes a quarter of the machine (30 GB on defiant) as
# its limit, so a leak or a request built to use memory could grow that far beside the models.
# The most used in two weeks was 104 MB (cluster-build#47). At the ceiling the app stops and
# launchd starts it again, rather than carrying on after an OutOfMemoryError in some thread.
exec java -Xmx256m -XX:+ExitOnOutOfMemoryError -jar "$JAR" "$@" >"$DIR/logs/bible.log" 2>&1 </dev/null
