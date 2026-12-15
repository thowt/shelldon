#!/usr/bin/env bash
# Runs a command (a Gradle call) and runs it again, up to three times in all, when it failed because
# a repository answered HTTP 429 (too many requests).
#
# Maven Central rate-limits the shared addresses of GitHub's runners from time to time, and a Gradle
# build that hits it stops while it resolves plugins or libraries: not a fault in this repository, and
# the same call a minute later passes. The same limit hits Robolectric, which downloads the Android jars it
# tests against from Maven Central while the unit tests run (that message reads "response code: 429").
# Any other failure is returned at once, so a failing test, a lint
# finding or a real build error is never repeated or hidden.
#
#   bash .github/scripts/retry-on-429.sh ./gradlew --console=plain :app:assembleOssDebug
set -u

max=3
wait_seconds="${RETRY_429_WAIT:-90}"
log="$(mktemp)"
trap 'rm -f "$log"' EXIT

attempt=1
while :; do
  "$@" 2>&1 | tee "$log"
  code="${PIPESTATUS[0]}"
  if [ "$code" -eq 0 ]; then
    exit 0
  fi
  if [ "$attempt" -lt "$max" ] && grep -q -E 'status code 429|response code: 429|429 Too Many Requests' "$log"; then
    attempt=$((attempt + 1))
    echo "::warning::A repository answered 429 (too many requests). Trying again in ${wait_seconds}s, attempt ${attempt} of ${max}."
    sleep "$wait_seconds"
    continue
  fi
  exit "$code"
done
