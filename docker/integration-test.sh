#!/usr/bin/env bash
#
# End-to-end integration test for the SonarQube BusinessWorks plugin.
#
# It spins up the custom SonarQube image (with the plugin) and checks that:
#   1. the server starts and reports the plugin as installed, with the bw5/bw6
#      languages, rule repositories and quality profiles registered;
#   2. a BW5 and a BW6 sample project are analysed end to end by the dockerised
#      sonar-scanner, producing files, issues from the plugin's own rules and
#      (BW5) the process measures;
#   3. neither the scanner nor the server (web/ce logs) report errors or the
#      plugin's parse failures.
#
# Usage:
#   docker/integration-test.sh
#
# Useful environment overrides:
#   KEEP_RUNNING=1   leave the SonarQube container up after the test
#   SQ_IMAGE=...     SonarQube image to test (default: sonarqube-custom:latest)
#   SCANNER_IMAGE=.. scanner image (default: sonarsource/sonar-scanner-cli:latest)
#   SQ_PORT=9000     host port to publish SonarQube on
#
set -euo pipefail

# --------------------------------------------------------------------------- #
# Configuration
# --------------------------------------------------------------------------- #
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

SQ_IMAGE="${SQ_IMAGE:-sonarqube-custom:latest}"
SCANNER_IMAGE="${SCANNER_IMAGE:-sonarsource/sonar-scanner-cli:latest}"
SQ_PORT="${SQ_PORT:-9000}"

NETWORK="bw-it-net"
SQ_CONTAINER="bw-sonarqube-it"

# Sample projects to scan.
BW5_SRC="${BW5_SRC:-src/test/resources/bw/bw5/SonarSamples}"
BW6_SRC="${BW6_SRC:-src/test/resources/bw/bw6/SonarSample}"
WORKSPACE_ROOT="target/it-workspace"

HOST_URL="http://localhost:${SQ_PORT}"          # reached from this host
NET_URL="http://${SQ_CONTAINER}:9000"           # reached from the scanner container

ADMIN_USER="admin"
ADMIN_PASS="admin"

STARTUP_TIMEOUT="${STARTUP_TIMEOUT:-300}"       # seconds to wait for SonarQube UP
CE_TIMEOUT="${CE_TIMEOUT:-180}"                 # seconds to wait for the analysis task

log()  { printf '\033[1;34m[it]\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m[it] ✓ %s\033[0m\n' "$*"; }
err()  { printf '\033[1;31m[it] ✗ %s\033[0m\n' "$*" >&2; }

# --------------------------------------------------------------------------- #
# Cleanup
# --------------------------------------------------------------------------- #
cleanup() {
  local rc=$?
  if [[ "${KEEP_RUNNING:-0}" == "1" ]]; then
    log "KEEP_RUNNING=1 -> leaving '${SQ_CONTAINER}' up at ${HOST_URL} (admin/admin)."
  else
    log "Tearing down containers and network..."
    docker rm -f "$SQ_CONTAINER" >/dev/null 2>&1 || true
    docker network rm "$NETWORK"  >/dev/null 2>&1 || true
  fi
  exit "$rc"
}
trap cleanup EXIT

# --------------------------------------------------------------------------- #
# Preflight
# --------------------------------------------------------------------------- #
command -v docker >/dev/null || { err "docker is not available"; exit 1; }
command -v curl   >/dev/null || { err "curl is not available";   exit 1; }
command -v jq     >/dev/null || { err "jq is not available";     exit 1; }

if ! docker image inspect "$SQ_IMAGE" >/dev/null 2>&1; then
  err "Image '$SQ_IMAGE' not found. Build it first with 'make build'."
  exit 1
fi

for d in "$BW5_SRC" "$BW6_SRC"; do
  [[ -d "$d" ]] || { err "Sample project not found at '$d'."; exit 1; }
done

# Elasticsearch inside SonarQube needs a high mmap count; warn if it's too low.
MMAP="$(cat /proc/sys/vm/max_map_count 2>/dev/null || echo 0)"
if [[ "$MMAP" -lt 262144 ]]; then
  log "WARNING: vm.max_map_count=$MMAP (<262144). SonarQube may fail to start."
  log "         Fix with: sudo sysctl -w vm.max_map_count=262144"
fi

# Remove leftovers from a previous run.
docker rm -f "$SQ_CONTAINER" >/dev/null 2>&1 || true
docker network rm "$NETWORK"  >/dev/null 2>&1 || true

# --------------------------------------------------------------------------- #
# Start SonarQube
# --------------------------------------------------------------------------- #
log "Creating network '$NETWORK'..."
docker network create "$NETWORK" >/dev/null

log "Starting SonarQube ('$SQ_IMAGE') as '$SQ_CONTAINER'..."
docker run -d --name "$SQ_CONTAINER" --network "$NETWORK" \
  -p "${SQ_PORT}:9000" \
  -e SONAR_ES_BOOTSTRAP_CHECKS_DISABLE=true \
  "$SQ_IMAGE" >/dev/null

log "Waiting for SonarQube to be UP (timeout ${STARTUP_TIMEOUT}s)..."
deadline=$(( SECONDS + STARTUP_TIMEOUT ))
status=""
while (( SECONDS < deadline )); do
  status="$(curl -fsS "${HOST_URL}/api/system/status" 2>/dev/null | jq -r '.status' 2>/dev/null || true)"
  if [[ "$status" == "UP" ]]; then break; fi
  if ! docker ps --format '{{.Names}}' | grep -q "^${SQ_CONTAINER}$"; then
    err "SonarQube container exited unexpectedly. Last logs:"
    docker logs --tail 40 "$SQ_CONTAINER" || true
    exit 1
  fi
  sleep 5
done
if [[ "$status" != "UP" ]]; then
  err "SonarQube did not become UP within ${STARTUP_TIMEOUT}s (last status: '${status:-none}')."
  docker logs --tail 40 "$SQ_CONTAINER" || true
  exit 1
fi
ok "SonarQube is UP."

# --------------------------------------------------------------------------- #
# Authentication token
# --------------------------------------------------------------------------- #
log "Generating an analysis token..."
TOKEN="$(curl -fsS -u "${ADMIN_USER}:${ADMIN_PASS}" \
  -X POST "${HOST_URL}/api/user_tokens/generate?name=it-$(date +%s)" \
  | jq -r '.token' 2>/dev/null || true)"
if [[ -z "$TOKEN" || "$TOKEN" == "null" ]]; then
  err "Could not generate a token (default admin credentials may have changed)."
  exit 1
fi
ok "Token generated."

# --------------------------------------------------------------------------- #
# Helpers
# --------------------------------------------------------------------------- #
FAIL=0
fail() { err "$*"; FAIL=1; }
api()  { curl -fsS -u "${ADMIN_USER}:${ADMIN_PASS}" "${HOST_URL}$1"; }

# Plugin-originated problems that only show up as log lines (the analysis still
# "succeeds"), e.g. a parser that silently fails on every file.
PLUGIN_LOG_PATTERNS='Unable to analyse|could(n.t| not) be parsed|Unable to parse|Error parsing|Not able to handle|Error reading|Exception'

# check_server_logs <phase>: fail on ERROR lines in SonarQube's own logs that
# involve the plugin, and on plugin log lines matching the patterns above.
# Unrelated server errors (e.g. no internet for the update center) are shown
# but do not fail the test.
check_server_logs() {
  local phase="$1" f out errors
  for f in web.log ce.log; do
    out="$(docker exec "$SQ_CONTAINER" sh -c "cat /opt/sonarqube/logs/$f 2>/dev/null" || true)"
    errors="$(grep -E ' ERROR ' <<<"$out" || true)"
    if grep -iqE 'tibco|BWPlugin|bw5|bw6' <<<"$errors"; then
      fail "Plugin-related ERROR lines in SonarQube $f ($phase):"
      grep -iE 'tibco|BWPlugin|bw5|bw6' <<<"$errors" | head -20 >&2
    elif [[ -n "$errors" ]]; then
      log "NOTE: unrelated ERROR lines in SonarQube $f ($phase):"
      head -5 <<<"$errors"
    fi
    if grep -iE 'tibco|BWPlugin' <<<"$out" | grep -qE "$PLUGIN_LOG_PATTERNS"; then
      fail "Plugin problems in SonarQube $f ($phase):"
      grep -iE 'tibco|BWPlugin' <<<"$out" | grep -E "$PLUGIN_LOG_PATTERNS" | head -20 >&2
    fi
  done
}

# --------------------------------------------------------------------------- #
# 1. Plugin is installed and registered its languages, rules and profiles
# --------------------------------------------------------------------------- #
log "Checking the plugin is installed..."
PLUGIN="$(api /api/plugins/installed | jq -c '.plugins[] | select(.key|ascii_downcase=="bwplugin") | {key,name,version}' || true)"
if [[ -z "$PLUGIN" ]]; then
  fail "Plugin 'BWPlugin' not reported by /api/plugins/installed."
  api /api/plugins/installed | jq -r '.plugins[] | "    \(.key) \(.version)"' >&2 || true
else
  ok "Plugin installed: $PLUGIN"
fi

for lang in bw5 bw6; do
  if api /api/languages/list | jq -e --arg l "$lang" '.languages[] | select(.key==$l)' >/dev/null; then
    ok "Language '$lang' registered."
  else
    fail "Language '$lang' not registered."
  fi
  rules="$(api "/api/rules/search?languages=${lang}&ps=1" | jq -r '.total' || echo 0)"
  if [[ "${rules:-0}" -ge 1 ]]; then ok "Language '$lang': ${rules} rules."; else fail "Language '$lang' has no rules."; fi
  active="$(api "/api/qualityprofiles/search?language=${lang}" | jq -r '[.profiles[] | select(.isDefault) | .activeRuleCount] | max // 0' || echo 0)"
  if [[ "${active:-0}" -ge 1 ]]; then ok "Language '$lang': default quality profile with ${active} active rules."; else fail "Language '$lang' has no default quality profile with active rules."; fi
done
check_server_logs "startup"

# --------------------------------------------------------------------------- #
# 2. Analyse the sample projects
# --------------------------------------------------------------------------- #
# scan_project <key> <name> <source dir> <language> [extra scanner args...]
# Copies the sample into its own workspace, runs the scanner, waits for the
# Compute Engine task and checks the results. Sets SCAN_ISSUES for the summary.
scan_project() {
  local key="$1" name="$2" src="$3" lang="$4"; shift 4
  local ws="${WORKSPACE_ROOT}/${key}" scanner_log
  log "=== ${name} (${key}) ==="
  rm -rf "$ws"; mkdir -p "$ws"
  cp -R "${src}/." "$ws/"
  cat > "${ws}/sonar-project.properties" <<PROPS
sonar.projectKey=${key}
sonar.projectName=${name}
sonar.projectVersion=1.0
sonar.sources=.
sonar.sourceEncoding=UTF-8
sonar.exclusions=**/.scannerwork/**,sonar-project.properties,scanner.log,README.md
PROPS
  scanner_log="${ws}/scanner.log"

  log "Running sonar-scanner ('$SCANNER_IMAGE')..."
  if ! docker run --rm --network "$NETWORK" \
      -e SONAR_HOST_URL="$NET_URL" \
      -e SONAR_TOKEN="$TOKEN" \
      -v "${REPO_ROOT}/${ws}:/usr/src" \
      "$SCANNER_IMAGE" "$@" 2>&1 | tee "$scanner_log"; then
    fail "Scanner failed for ${key}."
    return
  fi

  # The dockerised scanner works under /tmp, so report-task.txt is not on the
  # host; take the CE task id from the scanner output.
  local task status=""
  task="$(grep -oE 'api/ce/task\?id=[A-Za-z0-9_-]+' "$scanner_log" | head -1 | sed 's/.*id=//')"
  [[ -n "$task" ]] || { fail "No CE task id in the scanner output for ${key}."; return; }
  log "Waiting for analysis task ${task} (timeout ${CE_TIMEOUT}s)..."
  local deadline=$(( SECONDS + CE_TIMEOUT ))
  while (( SECONDS < deadline )); do
    status="$(api "/api/ce/task?id=${task}" | jq -r '.task.status' 2>/dev/null || true)"
    case "$status" in SUCCESS|FAILED|CANCELED) break ;; esac
    sleep 3
  done
  [[ "$status" == "SUCCESS" ]] || { fail "Analysis task for ${key} ended with status '${status:-timeout}'."; return; }
  ok "Analysis task completed (SUCCESS)."

  # Scanner-side problems: ERROR lines, and plugin warnings about files it could
  # not parse (these do not fail the analysis on their own).
  local errors
  errors="$(grep -E '(^|[0-9] )ERROR[: ]' "$scanner_log" || true)"
  [[ -z "$errors" ]] || { fail "ERROR lines in the scanner output for ${key}:"; head -20 <<<"$errors" >&2; }
  errors="$(grep -E '(^|[0-9] )WARN[: ]' "$scanner_log" | grep -E "$PLUGIN_LOG_PATTERNS" || true)"
  [[ -z "$errors" ]] || { fail "Plugin parse warnings in the scanner output for ${key}:"; head -20 <<<"$errors" >&2; }
  grep -q "Sensor ProcessRuleSensor\|Sensor .*BusinessWorks\|Sensor .*bw" "$scanner_log" \
    || log "NOTE: no plugin sensor line found in the scanner output (log format may differ)."

  # Results.
  local files issues rules foreign
  files="$(api "/api/measures/component?component=${key}&metricKeys=files" \
    | jq -r '.component.measures[]? | select(.metric=="files") | .value' || true)"
  files="${files:-0}"
  issues="$(api "/api/issues/search?componentKeys=${key}&resolved=false&ps=1&facets=rules")"
  SCAN_ISSUES="$(jq -r '.total' <<<"$issues")"
  rules="$(jq -r '[.facets[] | select(.property=="rules") | .values[].val]' <<<"$issues")"
  foreign="$(jq -r --arg l "$lang" '[.[] | select(startswith($l + ":") | not)] | join(", ")' <<<"$rules")"

  log "Rules triggered:"
  jq -r '.facets[] | select(.property=="rules") | .values[] | "    \(.val): \(.count)"' <<<"$issues"
  log "Measures:"
  api "/api/measures/component?component=${key}&metricKeys=files,ncloc,violations,processes,groups,activities,transitions" \
    | jq -r '.component.measures[]? | "    \(.metric): \(.value)"' || true

  [[ "$files" -ge 1 ]]         || fail "${key}: expected at least 1 analysed ${lang} file, got ${files}."
  [[ "$SCAN_ISSUES" -ge 1 ]]   || fail "${key}: expected the plugin to raise at least 1 issue, got ${SCAN_ISSUES}."
  [[ -z "$foreign" ]]          || fail "${key}: issues from rules outside the '${lang}' repository: ${foreign}."
  log "${key}: files=${files} issues=${SCAN_ISSUES} rules=$(jq length <<<"$rules")"
}

scan_project "bw5-it-sample" "BW5 Integration Test Sample" "$BW5_SRC" bw5 -Dsonar.bw5.file.suffixes=.process
BW5_ISSUES="$SCAN_ISSUES"
# Issue #24: the BW5 metric sensor must save its measures, so they show on the report.
PROCESSES="$(api "/api/measures/component?component=bw5-it-sample&metricKeys=processes" \
  | jq -r '.component.measures[]? | select(.metric=="processes") | .value' || true)"
[[ "${PROCESSES:-0}" -ge 1 ]] || fail "bw5-it-sample: expected 'processes' measure >= 1 (issue #24), got ${PROCESSES:-0}."

scan_project "bw6-it-sample" "BW6 Integration Test Sample" "$BW6_SRC" bw6
BW6_ISSUES="$SCAN_ISSUES"

# --------------------------------------------------------------------------- #
# 3. Server logs after the analyses
# --------------------------------------------------------------------------- #
check_server_logs "after analysis"

echo
log "Summary: plugin=${PLUGIN:-missing}  bw5 issues=${BW5_ISSUES:-0} processes=${PROCESSES:-0}  bw6 issues=${BW6_ISSUES:-0}"
if [[ "$FAIL" -ne 0 ]]; then
  err "Integration test FAILED."
  exit 1
fi
ok "Integration test PASSED."
log "Dashboards: ${HOST_URL}/dashboard?id=bw5-it-sample  ${HOST_URL}/dashboard?id=bw6-it-sample"
