#!/usr/bin/env bash
# ShizukuV (Victorious Framework): run Gradle, retrying ONLY when a dependency download was refused with HTTP 429.
#
# Why: Maven Central answers 429 to shared egress addresses (GitHub-hosted runners, corporate proxies). A rerun
# normally succeeds, and a red build caused by that says nothing about the code.
#
# What it will NOT do: retry a test failure, a compile error, a lint failure or any other non-zero exit. A retry
# happens only if the output shows a 429 / "Too Many Requests" AND a failed dependency fetch ("Could not resolve",
# "Could not GET", "Could not HEAD" or "Could not download"). Anything else exits with Gradle's own status at once.
#
# Usage:  scripts/gradle-retry.sh <gradle arguments...>
# Env:    GRADLE_RETRY_MAX (default 3 attempts), GRADLE_RETRY_DELAY (seconds between attempts, default 30),
#         GRADLE_CMD (default ./gradlew; set to a stub to test this script).
set -uo pipefail

max="${GRADLE_RETRY_MAX:-3}"
delay="${GRADLE_RETRY_DELAY:-30}"
cmd="${GRADLE_CMD:-./gradlew}"
log="$(mktemp)"
trap 'rm -f "$log"' EXIT

is_download_429() {
  grep -qE 'status code 429|HTTP 429|Too Many Requests' "$log" &&
    grep -qE 'Could not (resolve|GET|HEAD|download)' "$log"
}

attempt=1
while :; do
  "$cmd" "$@" 2>&1 | tee "$log"
  status="${PIPESTATUS[0]}"
  [ "$status" -eq 0 ] && exit 0
  if ! is_download_429; then
    exit "$status"
  fi
  if [ "$attempt" -ge "$max" ]; then
    echo "gradle-retry: dependency download still answered 429 after $attempt attempts; giving up." >&2
    exit "$status"
  fi
  echo "gradle-retry: dependency download answered 429 (attempt $attempt of $max); retrying in ${delay}s." >&2
  attempt=$((attempt + 1))
  sleep "$delay"
done
