#!/usr/bin/env bash
set -euo pipefail

# Retry transient Maven/network failures (such as HTTP 429 rate limits) in CI
# while failing immediately on actual compilation, R8, or unit test failures.
log_file="$(mktemp)"
trap 'rm -f "$log_file"' EXIT

max_attempts=3
for attempt in $(seq 1 "$max_attempts"); do
  if bash gradlew --no-daemon "$@" 2>&1 | tee "$log_file"; then
    exit 0
  fi
  if [ "$attempt" -eq "$max_attempts" ] || ! grep -qE 'Received status code 429|Could not get resource|Read timed out|Connection reset|502 Bad Gateway|503 Service Unavailable|MavenArtifactFetcher|HttpURLConnection' "$log_file"; then
    exit 1
  fi
  echo "::warning::Transient download failure on Gradle attempt $attempt/$max_attempts; retrying in 15s..."
  sleep 15
done
