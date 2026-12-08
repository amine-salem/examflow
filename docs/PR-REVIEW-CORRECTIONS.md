# PR review and corrections — final integration, 8 Dec 2026

Nine pull requests (#20–#28) were open on the last day, all reported complete by their authors.
There was no time left to send anything back, so each was reviewed, merged as its author wrote it,
and then corrected on top. **Every correction is listed here**, with the reason it was needed and
how it was verified.

| Author | GitHub | PRs |
|---|---|---|
| Talel | `TalelBrahmi54` | #20, #21, #22, #23 |
| Raid | `RaedTN` | #24, #25, #27, #28 |
| Abedorahmen | `mmabdour-crypto` | #26 |
| Amine | `amine-salem` | the integration branch and these corrections |

## How it was integrated

Everything was merged onto `integration/final`, proven there, and merged into `main` once, so `main`
never sat in a broken state. Each PR was merged **unmodified** — nobody's branch was rewritten, and
the corrections are separate commits that name the PR they correct.

Merge order was forced by three facts:

- **#21 ⊂ #22** and **#25 ⊂ #24.** Each pair is a stack, not two alternatives: `#21`'s head is an
  ancestor of `#22`, and `#25`'s head is an ancestor of `#24`. Merging the superset marks the
  subset merged too, which is why all nine show as merged although only seven were merged by hand.
  Merging the subsets separately would have produced empty diffs.
- **#20 must precede #21/#22.** `RegistrarClient` reads the fault code strictly from the SOAP
  `<detail>` element, and only #20 makes registrar-service emit one.
- **#26 must precede #24**, so the one compile break between them is fixed in a single place.

Final order: **#20 → #22 → #26 → #24 → #27 → #23 → #28.**

One further commit arrived from Raid while integration was under way —
`fix(monitoring): ignore closed sessions in PresenceSweeper`, so that ending an exam no longer
raises a false `DISCONNECTED` alert. It was written against this branch, merged cleanly, and is
included in everything reported below.

---

## 1. Blocks the build or startup

### 1.1 `MonitoringServiceImpl` did not compile — #24 against #26

`session-service/.../monitoring/MonitoringServiceImpl.java:112`

**This is the most important finding in this document.** #24 and #26 are each correct on their own
and green in isolation. Only their combination fails, so neither author could have seen it.

#26 changed the broadcaster to hold a *set* of listeners per key and replaced `unregister(String)`
with `unregister(String, Consumer)`. #24's `liveExam` handler registered an **inline lambda** —
never stored anywhere — and still called the one-argument form, which no longer exists.

Beyond compiling, the stored reference is needed for correctness: without a `Consumer` to hand
back, every reconnect would leave a dead listener in the set forever.

*Fix:* hold the `Consumer<SessionEvent>` in a field, pass it to the two-argument `unregister`.
*Verified:* `mvn -f session-service/pom.xml compile` failed at `MonitoringServiceImpl.java:112`
before the change and passed after. 19 tests green.

### 1.2 Two `EligibilityPort` beans — #22

`exam-service/.../integration/registrar/RegistrarEligibilityAdapter.java:26` — `@Profile("!fake")`

Spring profile **groups expand downward only**: activating a member never activates the group
name. So under `SPRING_PROFILES_ACTIVE=fake-registrar`, `fake` is *not* in the active set, `!fake`
is true, and the real adapter registered alongside `FakeEligibilityPort @Profile("fake-registrar")`.
`StartExamUseCase` injects a single `EligibilityPort`, so the context failed with
`NoUniqueBeanDefinitionException` — **the container would not start at all.**

`@Profile("!fake-registrar")` is correct in all four profile combinations, where `!fake` is correct
in three:

| Active profiles | Fake bean | Real adapter | `!fake` | `!fake-registrar` |
|---|---|---|---|---|
| `fake-registrar` | on | — | **both on** | correct |
| `fake` → `fake, fake-registrar, fake-session` | on | off | correct | correct |
| `fake-session` | off | on | correct | correct |
| none (what compose uses now) | off | on | correct | correct |

*Fix:* `@Profile("!fake-registrar")`.
*Verified:* the stack now starts with no profile at all and `exam-service` reports healthy.

### 1.3 Same predicate on the publication job — #22

`exam-service/.../integration/registrar/GradePublicationJob.java:25` — same `@Profile("!fake")`.
Under `fake-registrar` the job would have fired real SOAP at the registrar every five seconds while
eligibility was faked. Fixed the same way.

---

## 2. Blocks the demo

### 2.1 The anti-cheat chain was severed — no PR owned this

`exam-service/.../integration/session/SessionGrpcAdapter.java:119`

`sendActivity` threw `UnsupportedOperationException` **by design**: `SendActivityEvents` lives on
`MonitoringService` in `monitoring.proto`, not on `SessionService`, so the session stub could not
carry these events at all. The throw was deliberate — returning normally would have answered `204`
while silently discarding every tab switch, paste and heartbeat.

#27 added the controller that calls it. #24 added the server that implements it. **No PR added the
client in between**, so `POST /activity` answered `500` and anti-cheat recorded nothing.

*Fix:* a real client-streaming call on its own `MonitoringServiceStub`, synchronous on purpose —
the contract promises `204` only once session-service has accepted the batch, and `503
SESSION_SERVICE_UNAVAILABLE` when it has not. Errors go through the same `translate()` as every
other call, so a closed session is still `409 SESSION_CLOSED` rather than a blanket `503`.
*No page change was needed:* `exam.js` already sent `{type, at}` capped at 50, matching #27's
`ActivityItem` and `@Size(max = 50)` exactly.

### 2.2 The teacher feed could never receive anything — #26

`session-service/.../sessions/SessionServiceImpl.java:60`

`WatchRequest` declares `oneof scope { session_id = 1; exam_id = 2; }`. The method read
`request.getSessionId()` unconditionally, which returns `""` for an exam-scoped watch — so the
teacher's stream registered under the empty key while `ActivityProcessor` and `PresenceSweeper`
broadcast under the exam id. Nothing could ever arrive.

This is bug 3 of `docs/session-service-bugs.md`. #26 fixed bugs 1 and 2 (two tabs evicting each
other, and closing one silencing both) and left this one.

*Fix:* key on `getScopeCase() == EXAM_ID ? getExamId() : getSessionId()`.

### 2.3 Every SOAP call went to exam-service's own loopback — compose

`registrar-client.yml:5` defaults to `localhost:8083`, which **inside the exam-service container is
exam-service itself**. Neither my working copy nor #28 set `REGISTRAR_SERVICE_HOST`, so every
eligibility check would have been refused, and the circuit breaker would then have opened and
started refusing healthy students too.

*Fix:* `REGISTRAR_SERVICE_HOST: registrar-service`, `REGISTRAR_SERVICE_PORT: "8083"`, and
`depends_on: registrar-service: service_healthy`. **#23 had this right** and it was taken from there.

### 2.4 The simulator pointed at itself — compose, three different names

`exam-simulator/src/main/resources/application.yml` reads **`GATEWAY_BASE_URL`** and nothing else.
All three versions of the compose file disagreed:

| Version | Variable | Result |
|---|---|---|
| my working copy | `EXAM_API_BASE` | ignored |
| #23 | `GATEWAY_URL` | ignored |
| #28 | `GATEWAY_BASE_URL` | **correct** |

The two wrong names left the default `http://localhost:8080/api/v1` in place, which inside the
container is the simulator itself — every `startExam` would have failed with connection refused.
*Fix:* #28's name, in the one surviving block.

### 2.5 A missing `.env` key aborted the whole stack — #28

#28 made five monitoring thresholds **hard-required** (`${STARTUP_GRACE:?…}` and four others).
`STARTUP_GRACE` is new in #24, so **every teammate's existing `.env` predates it** — including the
one on this machine, written the previous evening. `docker compose up` would have failed instantly.

*Fix:* `:-` with a default for all five. Each already defaults in `monitoring.yml` *and* in
`MonitoringProperties`, so a missing value is harmless. Database passwords keep `:?` — those must
fail loudly.

### 2.6 A healthcheck that could never pass — #28

#28's `session-service` healthcheck probes `/actuator/health/readiness`, but session-service's
`application.yml` has no `management` block and Spring Boot only enables the probes by itself under
Kubernetes — so that path returns 404, the container never becomes healthy, and anything gated on
it never starts. *Fix:* kept `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED: "true"` from my version.
(#23 avoided this differently, by probing plain `/actuator/health`.)

### 2.7 #23's and #28's compose hunks were otherwise regressions

All three versions rewrote the same placeholder, so a three-way conflict was unavoidable. Resolved
by keeping my service blocks and importing only what the others genuinely added. Discarded from
#23: hardcoded host ports (`8081:8081`, `8080:8080` — both taken on a stock Windows box by Oracle
TNS and Apache httpd), healthchecks duplicating ones the Dockerfiles already declare, and
`session-service: service_healthy` on exam-service (the gRPC channel is lazy, so `service_started`
is correct and one unproven probe should not block the demo). Discarded from #28: its compose hunk
omitted `exam-service` and `api-gateway` entirely.

---

## 3. Degrades the demo

### 3.1 Alerts arrived with `level: null` — #24

`session-service/.../monitoring/ActivityProcessor.java:104` sent `setLevel("CRITICAL")`.
exam-service parses it into `SessionEvent.Level`, which is `{WARNING, ALERT}`, so `parseEnum`
logged a warning and yielded `null`. #24's own `PresenceSweeper.java:70` already sent `"ALERT"` —
the two emitters disagreed with each other. *Fix:* one word.

### 3.2 Grade publication could starve the expiry job — #22

`SchedulingConfig`'s own Javadoc justified Spring's **default single-threaded** `TaskScheduler` on
the grounds that `SubmissionExpiryJob` was the only scheduled work. #22 broke that premise.
`publishPendingGrades` is blocking, takes up to 50 rows per sweep, and each SOAP publish costs two
attempts plus backoff — about six seconds — when the registrar is unreachable. One sweep could hold
the only scheduler thread for **minutes**, during which nothing expires and nobody is graded.

*Fix:* a `ThreadPoolTaskScheduler` with `poolSize = 2`, and the Javadoc rewritten to say why. Two
is enough: `fixedDelay` still serialises each job against itself.

### 3.3 The teacher stream could never answer 404 — #27

`ExamMonitorController` opened the stream without checking the exam existed, so a mistyped id
produced a **silent, permanently empty `200`** — during a demo, indistinguishable from "monitoring
is broken". `contracts/errors.md` and `contracts/openapi/exam-service-v1.yaml` both require
`EXAM_NOT_FOUND` here, and `teacher.js` was already written to tell a 404 *with* a code from a bare
one. *Fix:* `exams.existsById(id)` before `new SseEmitter(...)`; `@PathVariable` becomes `UUID`,
matching every other endpoint.

### 3.4 A leaked gRPC stream and thread per failed connection — #27

`watchExam` was called **before** `emitter.onCompletion(cleanup)` was registered. When the listener
fails synchronously — which it does whenever session-service is down — `ResponseBodyEmitter`
.initialize` takes its already-complete branch and never invokes a callback registered afterwards,
so `subscription.close()` and `keepAlive.shutdown()` never ran. *Fix:* register the callbacks and
keep-alive first, hold the subscription in an `AtomicReference`, then open the stream.

### 3.5 Broken-pipe noise — #27

`completeWithError(e)` on a dead client re-dispatches the `IOException` through the container to the
exception resolvers, where it is logged as an unhandled 500. *Fix:* `complete()`, matching
`SessionEventsController`.

### 3.6 The teacher page leaked a stream per click — my own page

`teacher.js` probes the URL with `fetch` to classify the status, then opens a separate
`EventSource`. Harmless while the endpoint 404'd; once #27 made it answer `200`, every click of
Watch left an extra live SSE connection open — one extra gRPC watch and one extra keep-alive thread
in exam-service. *Fix:* an `AbortController`, aborted as soon as the status is known.

### 3.8 The session test passed once and then failed forever — pre-existing

`session-service/src/test/java/.../SessionIntegrationTest.java`

Not from any of these PRs, but it broke `mvn verify` on this machine and would have broken it on
yours. The test talks to the developer's **real** MongoDB with hardcoded ids and never cleaned
up, which bit twice over:

1. It left a session document behind. An hour later `ExpirySweeper` marked it `CLOSED`, and
   because `OpenSession` is idempotent every later run got that stale closed session back:
   `expected: <OPEN> but was: <CLOSED>`, permanently, until someone found and deleted the
   document by hand. A document from 04:08 was doing exactly this.
2. Giving the session a unique id was **not enough** — `exam_student_idx` is `UNIQUE` on
   `(examId, studentId)`, so the next run collided with its own leftover and failed with gRPC
   `UNKNOWN`, a much less obvious symptom.

*Fix:* all three ids are per-run and `tearDown` deletes what the test created.
*Verified:* three consecutive `mvn verify` runs, 20 tests green each, no documents left behind.

### 3.7 The simulator had no dependencies — #28

`docker compose --profile demo run --rm exam-simulator` started nothing it needed. *Fix:*
`depends_on` on `api-gateway: service_healthy` and `session-service: service_started`, since it
drives REST through the gateway and gRPC straight at session-service.

---

## 4. Cosmetic, fixed while there

| # | Where | Issue | Fix |
|---|---|---|---|
| 4.1 | both #27 controllers | no `@ResponseBody`, no springdoc annotations — springdoc **skips** a `@Controller` without `@ResponseBody`, so neither operation appeared in Swagger | added both, matching `SessionEventsController` |
| 4.2 | `MonitoringConfig` (#24) | `@EnableScheduling` duplicated from `SessionServiceApplication:8`; `@ConditionalOnMissingBean` is only honoured in an `@AutoConfiguration` class | both removed |
| 4.3 | `GradePublicationJob` (#22) | `@Scheduled(fixedDelay = 5000)` as a literal cannot be slowed or parked | `fixedDelayString = "${examflow.publication.fixed-delay-ms:5000}"` |
| 4.4 | `EligibilitySnapshotId` (#22) | no-arg constructor `protected`; JPA specifies `public` for an `@IdClass` | made `public` |
| 4.5 | `RegistrarClient:60` (#21) | ignored `response.isEligible()`, so `eligible=false` with no fault would **fail open on an authorisation decision** | treated as unavailable; the registrar cannot say which rule was broken, so it is not guessed at |
| 4.6 | `RegistrarEligibilityAdapter:101` (#21) | `IllegalStateException` surfaced as a 500 with no `code`, which `contracts/errors.md` forbids | `503 REGISTRAR_UNAVAILABLE` |

---

## 5. Infrastructure added during integration

**Maven cache mounts in all five Dockerfiles.** Not a PR defect. Every image ran its own
`mvn package` with no shared cache, re-downloading the whole dependency tree each time — and
because a failed `RUN` layer caches nothing, each retry restarted from zero. Two builds failed on
transient `Premature end of Content-Length delimited message body` errors before
`--mount=type=cache,id=examflow-m2,target=/root/.m2` was added. The third build succeeded and later
builds are fast.

---

## 6. Tests

Totals after integration: **243 tests, all passing.**

| Project | Tests |
|---|---|
| exam-service | 203 |
| session-service | 19 |
| registrar-service | 16 |
| api-gateway | 3 |
| exam-simulator | 2 |

Three of **my own** tests asserted the old behaviour and were rewritten rather than deleted:

- `RestApiIntegrationTest$UnmappedPaths.teacherStreamIsNotDeployed` and `activityIsNotDeployed`
  documented Raid's gaps. Both endpoints exist now, so they became a `LiveEndpoints` class
  asserting the real contract — including `404 EXAM_NOT_FOUND` on the teacher stream, which is the
  regression test for §3.3. A new `genuinelyUnmappedPathIs404WithoutACode` keeps the
  `ErrorResponse` fix covered, since the paths it used to test are now mapped.
- `SessionGrpcAdapterTest$Activity.refusesInsteadOfDiscarding` asserted the deliberate
  `UnsupportedOperationException`. It became coverage of the new proto mapping, driven off
  `ActivityType.values()` so adding a type fails the build rather than silently sending
  `ACTIVITY_TYPE_UNSPECIFIED`.

No test was weakened or deleted to make the build pass.

---

## 7. What was verified on the running system

All seven containers healthy, **no Spring profile active** — every leg real, nothing faked.
Run on 8 Dec 2026 against `integration/final`.

| Check | Evidence |
|---|---|
| Context starts with the real SOAP adapter (§1.2) | `exam-service` healthy; log says `No active profile set` |
| Eligibility really goes over SOAP (§2.3) | `S002` → `403 FEES_UNPAID`, `S003` → `403 STUDENT_NOT_ENROLLED`, `S001` → `201`; and three rows in `eligibility_snapshot`, a table **only** the real adapter writes |
| Real gRPC chrono | one `tick` per second on the student stream; `FakeSessionPort` never ticks |
| Activity reaches session-service (§2.1) | `POST /activity` → `204`; `warning` events then appeared on the student stream at counts 2 and 3 |
| Teacher feed receives exam-scoped events (§2.2) | two `alert` events on `GET /exams/{id}/events` — impossible before the `oneof` fix |
| Alert level is parseable (§3.1) | payload carries `"level":"ALERT"`, not `null` |
| Teacher stream answers 404 properly (§3.3) | unknown exam → `404` **with** `code: EXAM_NOT_FOUND`; unmapped path → `404` **without** a code |
| SSE survives the gateway timeout | stream held open 20 s, well past the 10 s global `response-timeout` |
| Two tabs on one session (#26) | both tabs received all 11 ticks; closing one left the other ticking to 21 |
| Full student flow | three answer types saved (`204` each), submit → `grade20: 20.00` |
| Grade published over SOAP (#22) | row in registrar's own `published_grade`, 4.6 s after submit, `attempts = 0` |
| Auto-expiry with no browser | `EXPIRED` and graded **2.0–5.5 s** after `ends_at` across several sessions |
| Outage behaviour | `unavailable` + `retryAfterSec: 5` on the stream, chronometer **frozen**; `/start` and `/activity` → `503` + `Retry-After: 5` |
| Recovery | ticks resumed unaided; the first attempt or two still answer `503` because of gRPC reconnect backoff, clearing within ~20 s |
| Swagger (§4.1) | **12 operations**, up from 9 — the two new ones appear only because `@ResponseBody` was added |
| Simulator (#28) | 9 alerts in 60 s, all from `S101`, the designated cheater; the honest students raised none |
| Browser, both pages | teacher feed live with alert rows; student page `activity: reporting`, answers saved, handed in for `5.22 / 20`; **no console errors**, and **zero** `unhandled exception` lines in any service log |

Two honest caveats from that run, both now in the README's Known gaps:

- **Auto-expiry is 2–6 s, not a hard 5 s.** The sweep is a 5-second `fixedDelay`, so worst case
  is a full interval plus the grading work. One measured session took 5.5 s.
- **Recovery after a `session-service` restart is not instant** — gRPC backs off exponentially
  after repeated failures. The page's 5-second retry loop recovers on its own.

---

## 8. Known issues left in place, deliberately

- **`SessionIntegrationTest` binds the fixed port 9090** rather than `grpc.server.port=0`, so
  `mvn -f session-service/pom.xml verify` fails with two context-load errors whenever the stack is
  running. It is an environment clash rather than a defect, and it is now in the README's test
  section so the next person recognises it. (Its *other* two faults were real and are fixed —
  see §3.8.)
- **`SessionServiceImpl.mapToSessionInfo` calls `Instant.now()` directly**, which `CLAUDE.md`
  forbids in favour of an injected `java.time.Clock`. Pre-existing on `main` and not introduced by
  any of these PRs; fixing it means threading a `Clock` through session-service's session package.
- **The Postman collection puts `scheme://host/path` in the `host` array.** It resolves on import
  because Postman re-parses `raw`, and it only matters to Newman and `pm.request.url.getHost()`.
  The collection is otherwise accurate, including an activity body that matches #27 exactly.
- **Only `SOA101` and `OLD100` are seeded as courses.** An exam on any other `courseCode` publishes
  its grade, gets `EXAM_PERIOD_CLOSED`, and is marked `PUBLISH_REJECTED` **permanently, with no
  retry**. Demo exams must use `SOA101`. `OLD100` exists precisely to demonstrate the rejection.
- **No `.github/workflows/`.** There is no CI, and there never was; the `BLOCKED` state on all nine
  PRs was the code-owner review requirement alone. Every build and test run reported here was run
  by hand.
- **The Dockerfiles have no `dependency:go-offline` layer**, so `COPY src` invalidates the download.
  The cache mount in §5 makes this survivable rather than fixing it.
