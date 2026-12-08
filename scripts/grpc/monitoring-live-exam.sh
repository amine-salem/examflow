#!/usr/bin/env bash
# Bidirectional MonitoringService/LiveExam: sends Join for SESSION_ID / STUDENT_ID,
# then keeps the stream open and prints SessionEvents (ticks, warnings, alerts).
# Ctrl-C to stop.
#
# Example:
#   SESSION_ID=sess-1 STUDENT_ID=stu-1 ./scripts/grpc/monitoring-live-exam.sh
#   ./scripts/grpc/monitoring-live-exam.sh sess-1 stu-1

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

# Keep stdin open after Join so the server half stays alive (ticks keep coming).
# Closing stdin would complete the client stream and tear the LiveExam down.
(
  printf '%s\n' "{\"join\":{\"session_id\":\"${SESSION_ID}\",\"student_id\":\"${STUDENT_ID}\"}}"
  cat >/dev/null
) | grpcurl -plaintext \
  -import-path "${ROOT}/contracts/proto" \
  -proto session/v1/monitoring.proto \
  -d @ \
  "${HOST}:${PORT}" session.v1.MonitoringService/LiveExam
