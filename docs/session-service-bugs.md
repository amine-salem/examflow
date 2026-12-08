# session-service: four defects found while wiring the web page

Found on 8 Dec 2026 by driving the real stack (`docker compose up`, `exam-service` on profile
`fake-registrar`, so every tick below came over gRPC from your service). All four are in §9's
files, so none has been touched — this is a report, not a patch.

Ordered by what they cost. The first one costs a demo step and one of your own Done-when boxes.

---

## 1. Two tabs on one session break each other — `EventBroadcasterImpl`

```java
private final Map<String, Consumer<SessionEvent>> listeners = new ConcurrentHashMap<>();

public void register(String id, Consumer<SessionEvent> listener) {
    listeners.put(id, listener);     // one listener per session id
}
```

`SessionServiceImpl.watchSession` calls `broadcaster.register(sessionId, …)`, so the map holds
**one listener per session**, not one per subscription. A second tab on the same session
`put`s over the first, and the first tab stops receiving ticks — its chronometer simply freezes.

Why it matters more than it looks:

- Plan §9's Done-when box says *"two tabs show the same second every second"*.
- It is demo step 4, and §14's final checklist repeats it.
- The student page surfaces it clearly rather than hiding it: it never counts down locally, so a
  starved tab freezes and prints "clock not updating — last tick Ns ago". Good for diagnosis,
  bad on a projector.

## 2. Closing either tab silences both — same class

```java
public void unregister(String id) {
    listeners.remove(id);
}
```

`watchSession`'s `setOnCancelHandler` calls `unregister(sessionId)`. With one entry per session,
whichever tab closes removes the listener **for every tab on that session**. So even after
fixing (1) by any means that keeps a single key, closing one tab would still kill the other.

## 3. `WatchRequest`'s exam scope is ignored — `SessionServiceImpl:60`

```java
String sessionId = request.getSessionId();   // unconditional
…
broadcaster.register(sessionId, event -> { … });
```

But the contract defines a oneof:

```protobuf
message WatchRequest {
  oneof scope {
    string session_id = 1;
    string exam_id = 2;
  }
}
```

`SessionGrpcAdapter.watchExam` sends `exam_id`. On that request `getSessionId()` returns proto3's
default `""`, so the watch registers under the empty string and receives nothing, forever — no
error, no log, just silence.

This one is latent today because the teacher endpoint that would use it
(`GET /exams/{id}/events`, Raid's) is not deployed. It becomes a visible empty table the moment
he lands it, and it will look like *his* bug. Worth fixing before he gets there.

## 4. `tick` never carries `server_time` — `Ticker:35`

```java
SessionEvent event = SessionEvent.newBuilder()
        .setSessionId(session.getSessionId())
        .setTimerTick(TimerTick.newBuilder().setRemainingMs(remaining).build())
        // .setServerTime(...) missing
        .build();
```

`SessionEvent.server_time = 2` is in the contract, and `§6.5`'s `tick` payload lists it. You
already set it correctly on `SessionInfo` (`SessionServiceImpl:87`), so this is an omission in the
tick path alone, not a misreading of the contract.

Effect: every `tick` reaching the browser has `"serverTime": null`. The page degrades — it prints
"ticking (server time not sent by session-service)" instead of the server clock, and it
deliberately does **not** fall back to the device clock, since not trusting the device is the
entire reason the field exists. So nothing is broken; the feature is just absent.

---

## The fix for 1–3 is one change, not three

All three come from the registry being keyed by scope alone. Key it by a **per-subscription id**
and keep the scope beside it:

```java
private final Map<String, Subscription> listeners = new ConcurrentHashMap<>();

record Subscription(String scopeKey, Consumer<SessionEvent> sink) { }

// watchSession:
String scopeKey = request.getScopeCase() == WatchRequest.ScopeCase.EXAM_ID
        ? "exam:" + request.getExamId()
        : "session:" + request.getSessionId();
String subscriptionId = UUID.randomUUID().toString();
broadcaster.register(subscriptionId, scopeKey, sink);
// onCancel:
broadcaster.unregister(subscriptionId);          // only this tab
```

and broadcast to every subscription whose `scopeKey` matches. That gives (1) many tabs per
session, (2) a cancel that affects only the tab that cancelled, and (3) exam-scoped watches
that actually receive events — because branching on `getScopeCase()` is what builds the key.

`ConcurrentHashMap` is already the right container; only the key and value change.

(4) is one line in `Ticker`: `.setServerTime(toTimestamp(clock.instant()))`. Note `CLAUDE.md`
requires an injected `java.time.Clock` rather than `Instant.now()` — `SessionServiceImpl:87`
currently uses `Instant.now()` directly, which is worth changing in the same pass.

## How to check a fix

No new infrastructure needed:

1. `docker compose up -d --build session-service`
2. Teacher page at `http://localhost:8080/teacher.html` → create an exam, open the printed S001
   link **in two tabs**.
3. Both chronometers must show the same second, every second. Close one; the other must keep
   ticking.
4. For (4), the student page's chronometer caption should read "server time …" instead of
   "ticking (server time not sent by session-service)".
