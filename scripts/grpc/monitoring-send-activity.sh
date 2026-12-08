#!/usr/bin/env bash
# Client-stream MonitoringService/SendActivityEvents: 1 HEARTBEAT, 2 TAB_HIDDEN, 1 PASTE.
# Prints the ActivitySummary (events_received / warnings_raised / alerts_raised).
#
# Example:
#   SESSION_ID=sess-1 STUDENT_ID=stu-1 ./scripts/grpc/monitoring-send-activity.sh
#   ./scripts/grpc/monitoring-send-activity.sh sess-1 stu-1

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
HOST="${HOST:-localhost}"
PORT="${PORT:-9090}"
SESSION_ID="${1:-${SESSION_ID:-}}"
STUDENT_ID="${2:-${STUDENT_ID:-}}"

if [[ -z "${SESSION_ID}" || -z "${STUDENT_ID}" ]]; then
  echo "usage: $0 <SESSION_ID> <STUDENT_ID>" >&2
  echo "   or: SESSION_ID=... STUDENT_ID=... $0" >&2
  exit 1
fi

{
  cat <<EOF
{"session_id":"${SESSION_ID}","student_id":"${STUDENT_ID}","type":"ACTIVITY_TYPE_HEARTBEAT"}
{"session_id":"${SESSION_ID}","student_id":"${STUDENT_ID}","type":"ACTIVITY_TYPE_TAB_HIDDEN"}
{"session_id":"${SESSION_ID}","student_id":"${STUDENT_ID}","type":"ACTIVITY_TYPE_TAB_HIDDEN"}
{"session_id":"${SESSION_ID}","student_id":"${STUDENT_ID}","type":"ACTIVITY_TYPE_PASTE"}
EOF
} | grpcurl -plaintext \
  -import-path "${ROOT}/contracts/proto" \
  -proto session/v1/monitoring.proto \
  -d @ \
  "${HOST}:${PORT}" session.v1.MonitoringService/SendActivityEvents
