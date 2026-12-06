#!/bin/bash

# Assure-toi d'avoir grpcurl installé sur ta machine
# Commande : brew install grpcurl (Mac) ou télécharger le binaire (Windows)

echo "=== 1. Ouverture d'une session ==="
grpcurl -plaintext -d '{
  "session_id": "test-session-123",
  "exam_id": "exam-abc",
  "student_id": "student-xyz",
  "duration_seconds": 3600,
  "window_end": "2026-12-10T12:00:00Z"
}' localhost:9090 session.v1.SessionService/OpenSession

echo -e "\n=== 2. Vérification de l'état ==="
grpcurl -plaintext -d '{
  "session_id": "test-session-123"
}' localhost:9090 session.v1.SessionService/GetSessionState

echo -e "\n=== 3. Test de l'erreur NOT_FOUND ==="
grpcurl -plaintext -d '{
  "session_id": "session-inexistante"
}' localhost:9090 session.v1.SessionService/GetSessionState