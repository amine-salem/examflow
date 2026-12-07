# Session Service (gRPC) - Technical Report
**Author:** Abdourahamane
**Project:** ExamFlow

## 1. Overview
The `session-service` acts as the "clock" of the ExamFlow system. Its primary responsibility is to manage exam sessions, track the remaining time for each student, and monitor their activity. It communicates with the rest of the system exclusively via **gRPC**, ensuring high performance and strict contract adherence.

## 2. Architecture and Data Model
We used **MongoDB** to store session data, as it allows for flexible document structures and fast read/write operations.
The `Session` document includes:
- `sessionId`, `examId`, `studentId` (unique index to ensure one attempt per student per exam).
- `startedAt`, `endsAt` (computed using `min(now + duration, windowEnd)`).
- `status` (OPEN, CLOSED).
- `closeReason` (EXPIRED, SUBMITTED).

## 3. Core Features and Implementation
### 3.1. Session Lifecycle (Open/Close)
- **OpenSession:** Validates the request, computes the end time, and saves the session. It uses a unique index to prevent duplicate sessions for the same student. If the exam window has passed, it throws a `FAILED_PRECONDITION` error.
- **CloseSession:** Uses `MongoTemplate.findAndModify` with a `status = OPEN` condition. This guarantees thread safety and ensures only one caller can close a session at a time.
- **GetSessionState:** Computes the remaining time (`remaining = max(0, endsAt - now)`).

### 3.2. The Ticker and Expiry Sweeper
To provide a real-time countdown without overloading the network, two scheduled tasks run in the background:
- **Ticker:** Runs every second (`@Scheduled(cron = "* * * * * *")`) to broadcast `TimerTick` events to connected students via `EventBroadcaster`.
- **ExpirySweeper:** Runs every second to find sessions where `endsAt` has passed and closes them automatically with the reason `EXPIRED`.

### 3.3. Live Streaming (WatchSession)
We implemented the `WatchSession` gRPC server-streaming method. It allows the `exam-service` to subscribe to a specific session. 
**Crucial implementation detail:** Because gRPC streams are not thread-safe, every `onNext` call is synchronized on the `StreamObserver`. This prevents data corruption when the Ticker and the Activity Listener send events simultaneously.

## 4. Integration with Exam-Service
We created a `SessionGrpcAdapter` in the `exam-service` to implement the `SessionPort` interface. It maps gRPC errors to domain-specific exceptions (e.g., `NOT_FOUND` -> `SessionNotFound`) and enforces a strict **2-second deadline** on all unary calls, as required by the specifications.

## 5. Testing
We wrote an integration test using `InProcessServerBuilder` (via `GrpcCleanupRule`). It verifies:
1. Opening a session and retrieving its state.
2. Handling of `NOT_FOUND` errors.
3. Receiving ticks and closure events over the stream.
The tests pass successfully, proving the robustness of the gRPC implementation.