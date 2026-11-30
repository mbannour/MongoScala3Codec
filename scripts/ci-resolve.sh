#!/usr/bin/env bash
# Resolve dependencies before a CI job's real work, retrying transient failures.
#
# Maven Central occasionally answers "Not found" for artifacts that exist, which fails a
# matrix cell for no reason in the code. Resolving up front with a few retries keeps that
# noise out of the test results: a genuinely missing artifact still fails after the last
# attempt.
#
# Usage: scripts/ci-resolve.sh [sbt args...]   e.g. scripts/ci-resolve.sh ++3.7.4 update
set -uo pipefail

attempts=3
for attempt in $(seq 1 "$attempts"); do
  if sbt "$@"; then
    exit 0
  fi
  if [[ "$attempt" -lt "$attempts" ]]; then
    echo "::warning::Dependency resolution failed (attempt $attempt/$attempts), retrying in 30s"
    sleep 30
  fi
done

echo "::error::Dependency resolution failed after $attempts attempts"
exit 1
