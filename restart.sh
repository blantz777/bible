#!/bin/bash
# Restarts the Bible app (launchd daemon com.lantz.bible) and waits for its
# health endpoint.
exec "$(dirname "$0")/../cluster-build/ops/restart-service.sh" com.lantz.bible \
  http://localhost:8093/actuator/health 'bible-.*\.jar'
