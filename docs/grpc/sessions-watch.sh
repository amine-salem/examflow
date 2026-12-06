#!/bin/bash

echo "=== Observation du flux (WatchSession) pour test-session-123 ==="
grpcurl -plaintext -d '{
  "session_id": "test-session-123"
}' localhost:9090 session.v1.SessionService/WatchSession