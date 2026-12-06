#!/usr/bin/env bash
# ShizukuV (Victorious Framework): host-side test of scripts/gradle-retry.sh using stub "gradle" commands.
# No network, no Android SDK. Checks the exit status and the number of retries for each failure shape.
# The stub bodies below are written verbatim into files, so they are deliberately single-quoted.
# shellcheck disable=SC2016
set -uo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="$here/../gradle-retry.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fail=0

stub() { printf '#!/usr/bin/env bash\n%s\n' "$2" >"$work/$1"; chmod +x "$work/$1"; }

stub ok       'echo fine; exit 0'
stub flaky    'f="'"$work"'/count"; c=$(cat "$f" 2>/dev/null || echo 0); echo $((c+1)) >"$f"
if [ "$c" -lt 1 ]; then echo "Could not GET https://repo.maven.apache.org/x. Received status code 429 from server: Too Many Requests"; exit 1; fi
echo recovered; exit 0'
stub always   'echo "Could not resolve org.jetbrains.kotlin:foo. Received status code 429 from server: Too Many Requests"; exit 1'
# A test whose output merely mentions 429 / Too Many Requests must NOT be retried: no failed download is reported.
stub testfail 'echo "FAILED: expected 429 but was 500 (Too Many Requests case)"; exit 1'
stub compile  'echo "e: File.kt: Unresolved reference"; exit 3'
# A failed download that is not a 429 (for example a 404 or DNS failure) must not be retried either.
stub notfound 'echo "Could not resolve org.example:missing. Received status code 404 from server: Not Found"; exit 1'

# check <name> <expected exit> <expected retries>
check() {
  rm -f "$work/count"
  GRADLE_RETRY_DELAY=0 GRADLE_RETRY_MAX=3 GRADLE_CMD="$work/$1" bash "$script" x >"$work/out" 2>&1
  local rc=$? retries
  retries=$(grep -c 'retrying in' "$work/out")
  if [ "$rc" -eq "$2" ] && [ "$retries" -eq "$3" ]; then
    echo "ok   $1: exit $rc, $retries retries"
  else
    echo "FAIL $1: exit $rc (want $2), $retries retries (want $3)"; fail=1
  fi
}

check ok       0 0
check flaky    0 1
check always   1 2
check testfail 1 0
check compile  3 0
check notfound 1 0

[ "$fail" -eq 0 ] && echo "all gradle-retry checks passed"
exit "$fail"
