# Contrat SSE (Server-Sent Events)

Ce document définit les événements envoyés en temps réel aux pages web.

| Événement | Destinataire | Données (Payload) |
| :--- | :--- | :--- |
| `tick` | Étudiant | `remainingMs`, `endsAt`, `serverTime` (envoyé chaque seconde) |
| `warning` | Étudiant | `kind` (TAB_SWITCH, PASTE, DISCONNECTED), `count`, `message` |
| `closed` | Étudiant | `reason` (EXPIRED, SUBMITTED), `closedAt` |
| `alert` | Professeur | `sessionId`, `studentId`, `kind`, `level`, `at` |
| `presence` | Professeur | `sessionId`, `studentId`, `state` |
| `unavailable` | Les deux | `retryAfterSec` (le flux s'arrête et la page se reconnecte) |

**Note :** Les flux destinés au professeur reçoivent également un commentaire `: keep-alive` toutes les 15 secondes.