# ExamFlow — session handoff

**Written 7 Dec 2026, updated 7 Dec evening · deadline Tue 8 Dec 2026 · `main` at `6f433ba`**

**Latest:** **§7 items 4–9 are merged and on `main`** (PRs #16, #17, #18, #19; `main` =
`bdaa007`, zero PRs open, every feature branch fully merged). exam-service: **169 tests green on `main`**,
verified against a real Postgres. **`session-service` fails to build on `main`** - stale local
MongoDB, not a merge break: see §4.9. **§7 item 9 (gateway SSE routes) is done** and fixed a live
bug while it was at it - the gateway was returning 504 for *every* proxied request: see §4.10.
Next up: items 10–11 (the web page), the required REST integration test, and all of Raid's work.
See §2, §3.2, §3.2b, §3.3, §3.2c, §4.8, §4.9, §4.10.

> **This file is untracked on purpose.** It is candid about who wrote what and what was wrong
> with it. Do not `git add` it — if you run `git add -A`, exclude it. It sits in `docs/`
> only so it is easy to open, alongside the three `*_Git_Workflow_v1.pdf` files, which are
> also untracked.

**If you are a fresh session:** read sections 1–3 to start work, and section 6 before running
any build. Section 4 is the error catalogue — read it before repeating any of it.

---

## 1. The project in one minute

Online exam system, 4-person university SOA assignment. Source of truth for every rule is
`docs/ExamFlow_Team_Work_Plan_v1.1.pdf` (29 pages); section numbers below (§7, §6.2 …) refer
to it. `CLAUDE.md` holds the non-negotiables.

| Service | Port | Protocol | Owner | GitHub |
|---|---|---|---|---|
| api-gateway | 8080 | HTTP + static page | Amine | `amine-salem` (admin) |
| exam-service | 8081 | REST, PostgreSQL | Amine | — |
| session-service | 9090 gRPC, 8082 actuator | gRPC, MongoDB | Abedorahmen | `mmabdour-crypto` |
| registrar-service | 8083 | SOAP, PostgreSQL | Talel | `TalelBrahmi54` |
| exam-simulator | — | demo client | Raid | `RaedTN` |

Raid also owns `monitoring.proto`, `session-service/.../monitoring/`, and two controllers
*inside* exam-service (`live/ActivityController`, `live/ExamMonitorController`).

**Stack is pinned and must not change:** Java 17, Spring Boot 3.3.13, Maven (one project per
service, no aggregator pom), Spring Cloud 2023.0.6, net.devh grpc-spring-boot-starter
3.1.0.RELEASE, springdoc 2.6.0, Resilience4j 2.2.0.

**Seed students** (§6.9, seeded by Talel in `registrar-service/.../V2__seed_test_data.sql`):
`S001` normal · `S002` fees unpaid → `FEES_UNPAID` · `S003` not enrolled →
`STUDENT_NOT_ENROLLED` · `S101`–`S103` for the simulator. Course `SOA101` open, `OLD100`
closed → `EXAM_PERIOD_CLOSED`.

---

## 2. Where it stands (verified 7 Dec, not recalled)

`main` = `bdaa007`. **19 PRs, all merged. Zero open.** All four modules build on **JDK 17**:

| Module | Java files | Tests |
|---|---|---|
| exam-service | 76 | **169** pass |
| session-service | 11 | 2 pass |
| registrar-service | 12 | **0** — none written |
| api-gateway | 2 | **3** pass |

Contracts on `main`, all **frozen additive-only** per §6.1 (no renames, no removals; any change
needs a `contract/…` PR approved by every consumer):

```
contracts/openapi/exam-service-v1.yaml    12 operations, 10 paths (§6.2)      Amine
contracts/errors.md                       14 error codes + HTTP mapping (§6.6) Amine
contracts/proto/session/v1/session.proto   4 RPCs + SessionEvent (§6.3)        Abedorahmen
contracts/proto/session/v1/monitoring.proto SendActivityEvents, LiveExam       Raid
contracts/soap/registrar.xsd               3 operations, 4 faults (§6.4)       Talel
contracts/sse-events.md                    6 SSE events (§6.5)                 Abedorahmen
```

Working but unproven end to end: `api-gateway` serves `/` from `static/index.html` and proxies
`/api/v1/**` (verified by running it). `exam-service` starts under both the `fake` and default
profiles. **Nothing has ever been run with `docker compose`.**

**exam-service's REST layer was exercised against a real Postgres 16 on 7 Dec** (a throwaway
container, not compose — see §6). Verified by actual request, not by reading code: Flyway
`V202612071400` applies and `ddl-auto: validate` accepts every mapping; 201 + relative
`Location`; `status` computed, never stored; 400/403/404/409/422 all as `application/problem+json`
with the right `code`; no `correct` and no `acceptedAnswers` anywhere in a response; answer upsert
including the empty-selection case; idempotent submit; grading end to end (5/5 → `grade20`
20.00, which only passes if accent stripping works); results carrying `PUBLISH_PENDING`. One real
bug surfaced and was fixed — see §4.8.

Still empty: `exam-simulator/`, `postman/`, `scripts/`.

Merged but unfinished: `docker-compose.yml` exists and is good, but covers only the three
databases plus `registrar-service`.

### 2.1 What changed on 8 Dec, and what is now proven by running it

Everything in this subsection was observed, not inferred. Times are UTC.

**Compose runs the whole system.** `docker compose up -d --build` brings up **seven containers,
all healthy**: `exam-db`, `registrar-db`, `session-db`, `registrar-service`, `session-service`,
`exam-service`, `api-gateway`. The three service blocks that were missing are written, plus
`.dockerignore` (load-bearing: `session-service`'s `COPY . .` would otherwise bake `.env`, and
with it the database passwords, into an image layer that `docker history` exposes). `contracts/`
is deliberately **not** excluded — all four poms generate code from it.

Host **8080 is Oracle XE's TNS listener and 8081 is Apache httpd** on this machine, so the stack
runs on `GATEWAY_PORT=18080` / `EXAM_SERVICE_PORT=18081` from `.env`. Both are
`${VAR:-default}`, so nobody else's `.env` needs editing.

**The profile split works, and the demo now has real ticks.** `fake` is a profile *group*
activating `fake-registrar` + `fake-session`, so its old meaning is unchanged. Compose runs
`fake-registrar`: faked eligibility, **real gRPC**. Proven by the chronometer moving — the fake
session port never ticks.

**The web page works through the gateway** (§7 item 10, Done-when box 5). All six files are
served by WebFlux from `classpath:/static/` with correct content types. End to end, in a real
browser:

| Checked | Result |
|---|---|
| Teacher creates an exam with questions | 201, id and student deep links printed |
| Student starts as S001 | 201, session id and `endsAt` |
| Chronometer | 02:45 → 02:41 in 3.1 s - **four real ticks** over gRPC |
| Answers saved per question | 204 each, "saved hh:mm:ss" marker |
| Hand in | **20 / 20**, `SUBMITTED`, form locked by the `closed` event |
| `S002` / `S003` | 403 `FEES_UNPAID` / 403 `STUDENT_NOT_ENROLLED` |
| Reload mid-sitting | 409 `SESSION_ALREADY_EXISTS`, offers "Resume session …", resumes correctly |
| Teacher results lookup | three rows with grades |
| Browser console | **no JavaScript errors** - only the browser's own lines for statuses the page handles |

**Streams survive a real outage** (demo step 6). `docker compose stop session-service` →
the chronometer **froze** at 14:50 and the page said "clock not updating - last tick 11s ago",
`stream: retrying in 5s`, one banner. It never counted down locally, which is the whole point.
`docker compose start session-service` → `stream: live` and ticking again (08:20 → 08:08) with no
user action, and the outage banner retracted while the still-true activity banner stayed.

**Automatic expiry still grades with the browser closed** (Done-when box 3), now measured rather
than asserted: `ends_at 03:00:56Z`, row `IN_PROGRESS` at 03:00:55Z, **`EXPIRED` with a grade row
by 03:00:58Z - two seconds**, tab long since navigated away. `grade20` 0.00 is right: that
sitting answered nothing.

**Tests: 183 pass** (`mvn -f exam-service/pom.xml verify`), up from 169 — the 14 new ones are
`RestApiIntegrationTest`, the §7-mandated REST integration test, on a real PostgreSQL 16 via
Testcontainers. api-gateway's 3 still pass after the `management.endpoint.health.probes` edit,
which `GatewayRouteConfigTest` parses. See §4.13 for why `mvn verify` could not reach Docker at
first.

**Swagger shows 10 operations**, up from 9: the SSE endpoint was invisible because springdoc
skips a `@Controller` with no `@ResponseBody`. The remaining two of §6.2's twelve are Raid's.
`contracts/openapi/exam-service-v1-generated.yaml` is the export; the hand-written file stays
authoritative.

**Still not done:** Raid's `POST /activity` and `GET /exams/{id}/events` (both pages
feature-detect and degrade), the registrar SOAP adapter, `exam-simulator/`, `postman/`,
`scripts/`, CI, and `docs/rapport.pdf`.

---

## 3. What is left, most urgent first

### 3.1 `docker-compose.yml` — the demo blocker, Talel's

It defines `exam-db`, `registrar-db`, `session-db` and `registrar-service`. A comment promises
the rest "in the next commits"; those commits do not exist. So **`docker compose up --build`,
the command in `CLAUDE.md`, cannot bring up the system.** Missing: `exam-service`,
`session-service`, `api-gateway`, `exam-simulator`.

A full brief is already posted as a comment on PR #13. The three things that matter:

- **`context: .` (repo root) is mandatory** for exam-service and session-service, with
  `dockerfile: <service>/Dockerfile`. Both poms read `../contracts` for code generation, so
  with the service folder as context, `contracts/` falls outside it and protoc silently gets
  no input — the build succeeds and the service is broken.
- exam-service needs `EXAM_DB_HOST: exam-db` and `SESSION_SERVICE_HOST: session-service`.
  `EXAM_DB_PASSWORD` has no default by design (§4), so it must come through from `.env`.
- exam-service's health probe is under the prefix:
  `/api/v1/actuator/health/readiness`. api-gateway's is plain `/actuator/health/readiness`.

If Talel runs out of time, take it — but it is his §8 deliverable and §7 grades individuals
from Git history, so prefer his commits.

### 3.2 `feat/exam-domain` — MERGED (§7 items 4–6, PR #16)

**Built on 7 Dec, 11 commits, 135 tests green, verified against a real Postgres (§2).** The three
blocked teammates are unblocked: the real `SubmissionAccess` exists (`JpaSubmissionAccess`), and
so do `Grade` + `GradeRepository` with the four methods §6.7 promises Talel. The 403 hole in 3.3
is closed.

What landed, in Amine's §4.1 packages (`exam/ submission/ grading/ common/ port/`):

- `V202612071400__create_exam_schema.sql` — 8 tables. No status column on `exam` (decision 3);
  `submission.id` is the assigned session id (decision 2) with
  `uq_submission_exam_student` (decision 5); `answer_choice` has a composite FK back to `answer`,
  so "answered, nothing selected" is a real row.
- Entities, repositories, DTOs, class-level cross-field validators, five controllers,
  `ApiExceptionHandler`, `GradingEngine` (no Spring inside), and the six missing `port/`
  exceptions.
- `GradeRepository`'s three mutators are **load-mutate-save default methods, not
  `@Modifying @Query`**: a bulk update bypasses `@Version` and the decision-8 state machine.
  Talel should call them as-is and not "optimise" them into bulk updates.

**Still not done under this scope — stated plainly:**

- **§7's "Done when" asks for a REST integration test** (`@SpringBootTest` + MockMvc +
  Testcontainers Postgres). That box is unticked; the manual pass in §2 covers the same
  behaviours but is not repeatable in `mvn verify`. Testcontainers is already in the pom, so
  adding it touches no build file.
- ~~§7 items 7–8 are PR 2~~ — **done, on `feat/exam-start-finalize` (PR #17); see §3.2b.** The
  §2 verification predates it, which is why it had to seed a submission with SQL.

<details>
<summary>Original brief, kept for reference</summary>

- **Entities:** `Exam`, `Question`, `Choice`, `Submission` (id = sid,
  `UNIQUE(exam_id, student_id)`, status, `endsAt`, `eligibilitySource`), `Answer`
  (key: submission + question), `Grade` (status, attempts, `nextAttemptAt`, `lastError`,
  `publishedAt`, `@Version`).
- **Flyway `V1__…` migration** in `exam-service/src/main/resources/db/migration/` (the folder
  exists). §4.1 wants timestamped names, e.g. `V202612071400__create_exam_schema.sql`.
- **Repositories**, and `exam.statusAt(Instant)` computing `PLANNED` / `OPEN` / `CLOSED` from
  the exam's dates.
- **REST layer:** controllers for exams, questions, answers (upsert), submit, results. Bean
  Validation (`@NotBlank`, `opensAt < closesAt`, ≥2 choices and ≥1 correct for QCM). Answer
  keys `@JsonProperty(access = WRITE_ONLY)` — correct answers must never appear in a response.
  Saving an answer requires `IN_PROGRESS` and `now < endsAt + 2s`, else 409 `SESSION_CLOSED`.
- **`@RestControllerAdvice`** turning the existing `ErrorCode` enum into `ProblemDetail` +
  `code`, with `Retry-After: 5` on both 503s. The enum already carries `httpStatus()`, so this
  is close to a one-line lookup.
- **`GradingEngine`** — a plain class, no Spring inside. QCM_SINGLE full points for the right
  choice; QCM_MULTI full points only for exactly the correct set; SHORT compares normalised
  text (trim, lowercase, strip accents, collapse spaces). `grade20 = score / maxScore × 20`,
  `BigDecimal`, 2 decimals, `HALF_UP`.

**What it unblocks:** the real `SubmissionAccess` (Abedorahmen's and Raid's controllers, and
the security hole in 3.3), and `Grade` + `GradeRepository` (Talel's grade publishing).

</details>

### 3.2b `feat/exam-start-finalize` — MERGED (§7 items 7–8, PRs #17 and #18)

*Numbered 3.2b rather than 3.5 so that "the security hole in 3.3" and the other existing
references keep pointing at the right sections.*

Branched off `feat/exam-domain` rather than `main`, because it built on the domain that was then
still in PR #16. **Getting it onto `main` took a third PR, #18 - see §4.7 for why.** It is all on
`main` now.

- **`start/StartExamUseCase`** — all eight steps of §7 item 7 / diagram 11.1, plus
  `POST /exams/{id}/start` on `start/StartExamController`. Swagger now lists 9 operations.
- **`submission/SubmissionFinalizer`** — grading, the grade record and `sessionPort.close`, shared
  by `submit` and the expiry job, so handing in and running out of time cannot drift apart.
  `SubmissionService.submit` keeps only the ownership check.
- **`submission/SubmissionExpiryJob`** — a `@Scheduled` sweep every 5 s;
  `common/SchedulingConfig` turns `@Scheduled` on, which Spring Boot does not do by itself.

**Three decisions a reviewer should not quietly undo:**

- **`StartExamUseCase` has no `@Transactional`, on purpose.** Steps 4 and 6 are a SOAP call and a
  gRPC call, and a transaction spanning them pins a database connection for the length of their
  deadlines — a slow dependency becomes exhausted connections. The two writes are therefore
  separate single-statement transactions with the remote call in between, **and that split is the
  only reason `STARTING` means anything**: if `open()` fails, the row survives and the retry
  resumes the same session id. One transaction around step 6 would roll it back and the next
  attempt would mint a second id, breaking decision 5. Adding `@Transactional` here looks tidier
  and silently breaks the contract's "never a duplicate".
- **`SubmissionRepository.finishIfInProgress` is a guarded bulk update and must stay one.**
  `submit` and the expiry job can fire on the same submission at the same instant; a status check
  in Java lets both through, and both then *insert* a `Grade` keyed on `submission_id`, so the
  second insert hits the primary key and becomes a 500. Note this is the **opposite** call from
  `GradeRepository`, whose mutators stay load-mutate-save because `Grade` carries `@Version` and a
  four-state machine a bulk update would bypass. The two are not inconsistent — the shape of the
  transition differs.
- **Submitting a `STARTING` submission answers 404, not 409.** `errors.md` allows submit only 403
  and 404; `STARTING` means `sessionPort.open` never succeeded, so there is genuinely no session;
  and finalising it would lock the student at 0/20 instead of letting start resume the row.

**Verified against a real Postgres**, by request rather than by reading code: 422 before the
window opens; 403 `FEES_UNPAID` (S002) and `STUDENT_NOT_ENROLLED` (S003); 404 for an unknown exam;
201 with `Location: /api/v1/sessions/{sid}` and the submission `IN_PROGRESS` carrying
session-service's own `endsAt`; 409 `SESSION_ALREADY_EXISTS` on a second start; answers → submit →
`grade20` 20.00; a repeated submit returning the same result; 409 `SESSION_CLOSED` afterwards; a
seeded `STARTING` row **resumed with the same id and its `CACHE` source intact**; and — the
headline — a submission whose `ends_at` was pushed into the past going `IN_PROGRESS → EXPIRED`
with `grade20` 0.00 and `PUBLISH_PENDING`, **with no client request at all**. Zero `ERROR` lines
in the whole run.

**Not covered:** the 503 path on `sessionPort.open` is unit-tested but was not reproduced live,
because `FakeSessionPort` always succeeds. Still open after this: §7 items 10–11 (the web page),
the required REST integration test, and all of Raid's work. (§7 item 9 is now done — §3.2c, §4.10.)

---

### 3.2c `feat/gateway-sse-routes` — MERGED (§7 item 9, PR #19)

Two files: `api-gateway/src/main/resources/application.yml` and a new
`api-gateway/src/test/java/tn/examflow/gateway/GatewayRouteConfigTest.java`. Merged as `dda4987`
under merge commit `bdaa007`; verified on `main` by reading both files back out of git and running
`mvn -o -f api-gateway/pom.xml clean verify` (BUILD SUCCESS, `Tests run: 3`) — not by trusting the
green badge, for the reason §4.7 exists. The module had **no `src/test` at all** before this, so `mvn -f api-gateway/pom.xml verify` was passing vacuously —
the same failure mode §4.3 records for session-service. It now runs 3 tests.

What shipped:

- `exam-service-session-events` → `Path=/api/v1/sessions/*/events`, `metadata.response-timeout: -1`
- `exam-service-exam-events` → `Path=/api/v1/exams/*/events`, same metadata. **404s today** —
  it is Raid's unwritten `ExamMonitorController`. Declared anyway so the gateway needs no change
  when he lands it; it shadows nothing, since `/exams/{id}` is a different path.
- the pre-existing `exam-service` catch-all, unchanged, now **last** in the list
- global `httpclient.response-timeout: 10s` (was `0s` — see §4.10)
- all three routes keep the same `${EXAM_SERVICE_URI:...}` upstream and **no `StripPrefix`** (§6.4)

No session-service route. §7's wording implies two services, but both SSE endpoints are
exam-service's — session-service is gRPC-only and relays over gRPC. There is no
`SESSION_SERVICE_URI` anywhere, and adding one would have been wrong.

Verified live, with a 40-line Python SSE stub standing in for exam-service, so no Postgres, no
Mongo and no exam-service were needed. Same gateway, same upstream, same build:

| request | result |
| --- | --- |
| `/api/v1/exams` with `response-timeout=0s` forced | **504 in 0.14 s** (the old config) |
| `/api/v1/exams` as committed | 200 in 0.41 s |
| `/api/v1/sessions/S-1/events` | **24 ticks, still streaming at 24 s** |
| `/api/v1/exams/E-1/events` | 14 ticks, still streaming at 14 s |
| `/api/v1/anything/slow` (no dedicated route) | **504 at 10.03 s** |

That last row is what makes the stream rows mean anything. Without it, exam-service's own
`SseEmitter` sizing (`endsAt` + 60 s) could have been what held the stream open, and the gateway
change would have looked proven when it was not. Run both or neither.

**Why the test exists.** Both correctness properties here are invisible: route *order* in a YAML
list, and `-1` having to be a bare number. Each was shown to fail the test before being shipped —
the old config fails all 3, `-1s` fails only the metadata assertion, moving the catch-all to the
front fails only the routing assertion. The test parses `application.yml` with SnakeYAML and
matches the `Path=` predicates with **`PathPatternParser`, the same class
`PathRoutePredicateFactory` uses**, so it asserts which route *wins* for a concrete path rather
than comparing list indices — that also catches predicate drift. It guards against a
`src/test/resources/application.yml` shadowing the real file by asserting
`spring.application.name`. No Spring context, no `@SpringBootTest`, no new dependency.

### 3.3 Open security hole — any student can watch any stream

**CLOSED on 7 Dec** by `30f9dbd`, on `feat/exam-domain` (not yet on `main`).

`GET /api/v1/sessions/{sid}/events` had no ownership check, so anyone who guessed a session id
could watch another student's stream. `SessionEventsController` now calls
`submissionAccess.requireOwner(sid, studentId)` as its **first** statement, before the
`sessionPort.getState` probe. Verified live: a wrong student gets 403 `NOT_SESSION_OWNER`, an
unknown session 404, and a non-UUID sid 404 rather than a 500.

Three things worth knowing, because none is obvious from the diff:

- **The order is the point.** Ownership is a local indexed read; the probe is a remote gRPC call
  that can throw 503. Probing first would let an unauthorised caller trigger a gRPC call, and
  while session-service is down a 503 would mask the 403 the contract requires. The live test
  confirms the order: on the *same* unknown-to-the-fake session, the wrong student gets 403 while
  the owner gets 404.
- **`Accept: text/event-stream` would normally make the error a 406.** That is what a browser's
  `EventSource` sends, and content negotiation would refuse a JSON error body. Every handler in
  `ApiExceptionHandler` sets `.contentType(APPLICATION_PROBLEM_JSON)` explicitly to short-circuit
  it. Verified with that exact header. **Do not "tidy" those content types away.**
- **The emitter timeout is now derived**, from `submissionAccess.endsAt(sid)` plus 60 s, replacing
  a hardcoded four hours that both cut long streams short and leaked threads after a student
  finished.

Note this is a deliberate cross-owner edit: §9 lists the file as Abedorahmen's.

### 3.4 Smaller, still open

- ~~**`TimerTick` has no `ends_at`**~~ — **no contract PR is needed; this was wrong.** §6.5's
  `tick` payload can be assembled entirely inside exam-service: `remainingMs` from the proto,
  `serverTime` from the enclosing event, and `endsAt` from **`SubmissionAccess.endsAt(sid)`** —
  which is exactly why §6.7 puts that method on the interface. `SessionEventsController` now
  fills it there, preferring the event's own value if a later contract adds one. With one day
  left this matters: a contract PR needs every consumer's approval.
- ~~**§7 item 9 — the gateway's SSE routes — is unmet, and was missing from this list.**~~
  **DONE and merged** (PR #19) — see §3.2c and §4.10. It was not the small config job this entry assumed: the global
  `response-timeout: 0s` it describes was making the gateway return 504 for every proxied
  request, which nobody had noticed because no page talks through the gateway yet.
- **`/sessions/{sid}/events` does not appear in Swagger UI.** springdoc only scans
  `@RestController` or a `@Controller` with `@ResponseBody`, and that class is a plain
  `@Controller` (it must be, to return `SseEmitter`). The other 8 operations are listed. §7's
  "Done when" wants the agreed codes visible, so this is a real if cosmetic gap — Abedorahmen's
  file, so worth a word with him rather than a third cross-owner edit.
- **`submittedAt` serialises at two precisions.** The submit response is built from the
  in-memory entity (nanoseconds, from `Clock.systemUTC()`); a re-submit reads it back from
  Postgres `TIMESTAMPTZ` (microseconds). Same instant, different string —
  `…338812100Z` then `…338812Z`. Harmless today, but an idempotent endpoint returning two
  spellings of one field will confuse anyone diffing responses. One-line fix if wanted:
  truncate to micros when stamping.
- **Web page** (§7 item 11) — `api-gateway/src/main/resources/static/index.html` is a
  placeholder that only proves `GET /` is served.
- **No CI.** Zero GitHub Actions workflows. Nothing mechanically verifies anything, and the
  sole-approver model means no second pair of human eyes either. A per-service
  `mvn -f <service>/pom.xml verify` matrix is the single highest-value addition if there is time.

---

## 4. Error catalogue

Everything that went wrong, with cause and fix. Grouped by kind, not by date.

### 4.1 Tooling and environment (mine)

| Symptom | Cause | Fix |
|---|---|---|
| "too long to hand to the shell on Windows" | large heredoc passed to Bash | write the script with the Write tool, run `python <path>` |
| `Paragraph.__init__() got an unexpected keyword 'bullet'` | reportlab's parameter is `bulletText` | rename it |
| `pdftoppm is not installed` | poppler absent, so PDFs can't be rasterised for reading | extract text with pymupdf (`fitz`) instead |
| Blank boxes in generated PDFs | reportlab's built-in Helvetica/Courier are WinAnsi — no `→`, `☐`, `•` glyphs | use `->`, `[ ]`, `·` (U+00B7) |
| "CODEOWNERS is not on main" — **wrong** | **MSYS path conversion** rewrote `git show origin/main:.github/CODEOWNERS` into `origin\main;.github\CODEOWNERS` | prefix `MSYS_NO_PATHCONV=1` |
| A branch-protection setting silently did not apply | `gh api -f flag=true` sends the *string* `"true"` | use `--input` with a typed JSON body, then read the value back |
| `patterns in switch statements are a preview feature` | **type patterns in `switch` are preview on Java 17**, final in 21 | use `if/else instanceof` (final since 16), or switch over an *enum* |
| Gateway test returned `401` | **port 8080 is occupied** by PID 5744, which answers 401 — the gateway had failed to bind and the request hit a foreign server | retest on a free port; read the app log before trusting a response |
| `gh pr merge` refused: "base branch policy prohibits the merge" | admin bypass is a capability, not a default | pass `--admin` explicitly, even with `enforce_admins: false` |
| Two commands blocked by safety checks | one was an unreviewed merge to `main` (correct — that needs the user); the other a heredoc containing `${VAR:?…}`, which the rm-guard could not parse although nothing was deleted | for the second, write the file with the Write tool instead of a heredoc |

**The one worth remembering:** the MSYS case produced a wrong *finding*, not a failed command.
A tool quirk silently inverted a conclusion, and it was reported before being caught.

### 4.2 Repo and process

- **Talel's first branch was unmergeable.** `origin/soap` shared **no common ancestor** with
  `main` — he ran `git init` in a fresh folder instead of cloning. A rebase would have replayed
  19 files and conflicted on `CLAUDE.md`, `README.md`, `.gitignore` and a 990 KB PDF, none of
  which he owns. Advice was a fresh clone plus a file copy. He did it; `origin/soap` is deleted
  and his history now grafts on properly.
- **`enforce_admins: true` made the CODEOWNERS bootstrap impossible** — you cannot approve your
  own PR, and that PR is what installs the rule. Had to be turned off, which is also the
  correct long-term setting for a sole-approver model.
- **A stale claim of mine:** I flagged that Raid was not a collaborator. He had since been
  added as `RaedTN` with write access. Corrected.

### 4.3 PR #2 — session-service skeleton (Abedorahmen). Six defects, all fixed by him in `3a86f14`

1. `spring-boot-starter-parent` **3.2.0** instead of 3.3.13 — violates the pinned stack.
2. **`src/main/ressources/`** misspelled → `application.yml` never reached the classpath. Every
   value in it was *correct* and every one was dead: no 8082, no 9090, no Mongo URI.
3. Missing `javax.annotation:javax.annotation-api` → `protoc-gen-grpc-java` emits
   `@javax.annotation.Generated`, which left the JDK in Java 11, so generated stubs do not
   compile.
4. Dockerfile `RUN ./mvnw` — there is no Maven wrapper anywhere in the repo.
5. Dockerfile `COPY . .` from the service folder cannot reach `../contracts/proto`.
6. No `spring-boot-starter-test` → `mvn verify` had nothing to run and passed vacuously.

> **The lesson: that branch was green only because it contained no `.proto` file.** protoc had
> no input, so defect 3 could not fire. Merging `session.proto` broke it. **Test the merge, not
> the branch** — this was proved by building the two together in a scratch worktree.

Also noted, not fixed (cosmetic): base package `tn.examflow.session.v1` where §6.9 says
`tn.examflow.<service>`, so `@SpringBootApplication` roots its component scan on the
generated-protobuf package.

### 4.4 PR #9 — session-service logic and watch (Abedorahmen)

- **`@Rule GrpcCleanupRule` never fires.** It is a JUnit **4** rule and the tests run on JUnit 5
  (`org.junit.jupiter.api.Test`), which ignores `@Rule` entirely. He added `junit:junit:4.13.2`
  so it compiles. Tests still pass because the in-process server is started inline before
  `register()` — it just never shuts down.
- **`SessionIntegrationTest` is not hermetic.** It passed with **Docker not running**, because
  this machine has MongoDB installed natively on `127.0.0.1:27017`. On a clean machine or in CI
  it fails at the first `save()`. Testcontainers with `@ServiceConnection` would fix it.

### 4.5 PR #13 — registrar-service (Talel). The strongest work in the repo

Seed data matches §6.9 fault-for-fault, `.env.example` covers every §6.9 variable with a note
about keeping the Mongo password free of `@` and `/` because it goes into a connection URL, and
compose uses required-variable syntax, healthchecks with `condition: service_healthy`,
unpublished databases per §6.9 and the correct root build context.

Gaps: the compose file stops at registrar (see 3.1) · migrations are `V1__`/`V2__` rather than
§4.1's timestamped names — harmless since he is the only writer to `registrar-db` · **zero
tests**.

### 4.6 PR #14 — exam-service session integration (Abedorahmen). Twelve defects, every one invisible to a green build

`mvn verify` passed with 13 tests and reported none of this. Fixed on PR #15, except where noted.

**Blocking — the `fake` profile could not start.** `SessionGrpcAdapter` was `@Component` with
no profile while `FakeSessionPort` is `@Profile("fake")`, so both `SessionPort` beans
registered together. Proven by running the jar, not by reading:

```
APPLICATION FAILED TO START
Parameter 0 of constructor in tn.examflow.exam.live.SessionEventsController
required a single bean, but 2 were found: sessionGrpcAdapter, fakeSessionPort
```

Fixed with `@Profile("!fake")`. This also blocked `StartExamUseCase`, because without the
`fake` profile there is no `EligibilityPort` bean at all — no `RegistrarSoapAdapter` exists yet.

**Silent data loss** — all returned success and discarded the data, so they demo as working:

- `sendActivity` had an **empty body**: every tab switch, paste and heartbeat dropped while the
  endpoint answered 204. The anti-cheat feature would have demoed perfectly and recorded
  nothing. He genuinely could not implement it — §6.3 puts `SendActivityEvents` on
  `MonitoringService` in `monitoring.proto`, not `SessionService`. It now throws.
- `mapToPortEvent` handled **3 of 5** payloads; `Alert` and `PresenceChanged` fell through to
  `return null`, so `listener.onEvent(null)` reached the controller.
- `Warning.kind`, `Closed.reason` and `SessionInfo.closeReason` were **hardcoded `null`**
  though the proto carries all three — the page could not tell a tab switch from a paste, or an
  expiry from a submission.
- `Subscription` was `() -> { }`, so cancelling did nothing and **every abandoned browser tab
  leaked a gRPC stream**. His controller called `close()` at exactly the right moments; it just
  reached a no-op.

**Contract violations:**

- `PERMISSION_DENIED` **unmapped** → fell to `default` and became a bare `RuntimeException`,
  leaking `StatusRuntimeException` into business code and producing a 500 with no `code`, where
  `errors.md` requires 403 `NOT_SESSION_OWNER`.
- SSE payloads were not the §6.5 shapes: `tick` sent a bare number, `warning` only its message,
  and `unavailable` sent the literal string `"retryAfterSec: 5"` — `JSON.parse` in the page
  would throw.
- **No ownership check** — still open, see 3.3.

**Smaller:** every timestamp truncated to whole seconds (`Instant.ofEpochSecond(ts.getSeconds())`
drops `getNanos()`), in both directions · `session-client.yml` hardcoded
`static://localhost:9090`, broken under compose · `close()` ignored
`CloseSessionResponse.success` · exceptions named the literal `"unknown"` instead of the session id.

**Left alone deliberately:** `@GrpcClient` field injection (net.devh injects into fields and
setters, not constructor parameters) and the `close()` read-back (see 4.7).

### 4.7 My own wrong calls — recorded plainly

- **The `TimerTick` nit.** Reviewing PR #1 I noted `TimerTick` had no `ends_at` and called it
  "cheap to fix, additive, can land any time". Two days later the adapter hardcoded `null` for
  that field. *Additive* describes the **contract**; it says nothing about consumer code written
  around the hole in the meantime. Still open.
- **The sealed-interface claim.** I told Abedorahmen his `if/else instanceof` chain "opted out"
  of the exhaustiveness checking the sealed `SessionEvent` gives. **At Java 17 that checking
  does not exist** — switch type patterns are preview there, final in 21. My own compile error
  proved it an hour later. The defect was real; the explanation was wrong. A correction is
  posted on PR #14.
- **I lost a race I had just warned about.** I told you to merge #16 first because "GitHub
  retargets #17 to `main` automatically" - true, but it is an **asynchronous background job**, and
  the two `gh pr merge` commands ran a second apart. #17 therefore merged into
  `feat/exam-domain`, which had already gone to `main` and never went back: both PRs showed a
  green *Merged* badge while `main` was missing four commits and the entire `exam/start/`
  package. `gh pr merge` reports on the PR, not on where the code landed. **Merging a stack needs
  `gh pr edit <child> --base main` first, or a check that the retarget happened** - never two
  merges back to back. PR #18 cleaned it up.
- **A port of mine forces a wasteful round trip.** `SessionPort.close()` returns `SessionInfo`
  while the `CloseSession` RPC returns only `{success}`, so the adapter must call `getState`
  afterwards. That mismatch is mine, in my own interface.

### 4.8 The bug a green build could not see — `answer_choice` join columns

`feat/exam-domain` passed 134 unit tests and started cleanly under `ddl-auto: validate`. The
first real `PUT /sessions/{sid}/answers/{qid}` with choices returned **500**:

```
ERROR: insert or update on table "answer_choice" violates foreign key constraint
       "fk_answer_choice_answer"
  Detail: Key (submission_id, question_id)=(<question id>, <submission id>) is not present
          in table "answer".
```

Read the `Detail`: the two values are **swapped**. A multi-column `joinColumns` list is matched
**positionally** against the owner's key columns, not by the names written in it — and Hibernate 6
orders an embeddable's attributes **alphabetically**, so `AnswerId`'s key reads
`(question_id, submission_id)` even though the class declares `submissionId` first. Fixed in
`76144fe` by naming both ends with `referencedColumnName`.

Three lessons worth more than the fix:

- **`ddl-auto: validate` compares names and types, never semantics.** Both columns are `uuid`, so
  the swap was invisible: the service booted happily and failed on the first saved answer. Treat
  `validate` as a guard against *renames*, not against wrong mappings.
- **This is the exact gap the plan predicted** ("schema drift is the likeliest silent failure
  under unit-only testing") and it landed in the one table where two same-typed columns could
  trade places. The prediction was right; what it could not say was which table.
- **It is now a unit test.** `AnswerCollectionMappingTest` builds Hibernate's metamodel
  **offline — no database, no Docker** — and asserts the collection's key columns line up with the
  owner's primary key. It was confirmed to fail on the unfixed mapping before being kept. Any
  future multi-column `@CollectionTable` in this service should get the same treatment.

**My wrong first guess, for the record:** I read "FK violation on an assigned-id entity" and said
`merge()`-vs-`persist()`, the trap that made `Submission` and `Grade` implement
`Persistable<UUID>`. The `Detail` line disproved it in one glance. `Answer` needs no
`Persistable`. Read the database's own error before reaching for the familiar explanation.

---

### 4.9 `session-service`'s only real test fails on `main` — stale MongoDB, not a merge break

`mvn -f session-service/pom.xml verify` **fails on `main`**, and has done since 16:50 on 7 Dec:

```
SessionIntegrationTest.testOpenSessionAndGetState:66  expected: <OPEN> but was: <CLOSED>
```

**Not caused by merging exam-service.** The four modules are separate Maven projects with no
dependency between them, and the cause is entirely local state. Proof, read straight out of the
developer's own MongoDB (`mongodb://localhost:27017/session-db`, collection `sessions`):

```json
{"_id":"test-session-1","examId":"exam-1","studentId":"student-1","status":"CLOSED",
 "startedAt":"2026-12-07T15:50:58.982Z","endsAt":"2026-12-07T16:50:58.982Z",
 "closeReason":"EXPIRED"}
```

The test hardcodes the session id `test-session-1`, runs against the **native MongoDB on 27017**,
and never cleans up. `SessionService.openSession` is deliberately idempotent —
`repository.findById(sessionId).orElseGet(...)` — so a second run does not create a new session,
it **returns the one from the first run**. With `durationSeconds = 3600`, that document went
`OPEN -> CLOSED` an hour after it was first written, and every run since then has asserted
`"OPEN"` against a `CLOSED` document.

So the test passed when Abedorahmen wrote it, passed for one hour, and then failed permanently.
Nothing in the code changed. §6's old note ("native MongoDB makes session-service's non-hermetic
test pass here and fail everywhere else") is now **optimistic**: it fails here too.

**Immediate unblock** — delete the stale document (local test data only):

```bash
mongosh --quiet "mongodb://localhost:27017/session-db" --eval 'db.sessions.deleteOne({_id:"test-session-1"})'
```

That buys exactly one more passing hour, so it is a demo-day workaround, not a fix.

**The fix is Abedorahmen's** (§9 owns `session-service`), and it is one line — give the test a
fresh id per run instead of a shared constant:

```java
String sessionId = "test-" + java.util.UUID.randomUUID();
```

or clear the collection in `@BeforeEach`. Either removes the cross-run coupling. The deeper point
worth telling him: the test asserts on a *mutable* fixture it does not own, and `openSession`'s
idempotence — which is correct and required by the contract — is exactly what turns that into a
time bomb.

**Do not "fix" it by making `openSession` overwrite an existing session.** `SessionPort.open`'s
contract says "Safe to repeat: the same `sessionId` returns the same session", and
`StartExamUseCase` depends on it: resuming a `STARTING` submission calls `open` again with the
same id and must get the original session back, not a fresh one with a later `endsAt`.

### 4.10 The gateway was 504-ing every request, and the comment said it was fine

§7 item 9 looked like a ten-minute config job. It was, plus a live bug that had been sitting on
`main` unnoticed because **nothing talks through the gateway yet** — `static/index.html` is a
placeholder with no `EventSource`, and every test so far has hit exam-service on 8081 directly.

`application.yml` had `httpclient.response-timeout: 0s` under a five-line comment explaining that
this was deliberate, so SSE streams would not be severed. The comment was confidently wrong. From
the `spring-cloud-gateway-server-4.1.9` source:

- `HttpClientProperties.responseTimeout` is `private Duration responseTimeout;` with **no
  initialiser**. "No timeout" is the property being **absent** — `null`.
- `NettyRoutingFilter.getResponseTimeout(route)` takes the per-route `metadata` value when
  present (`>= 0` → `Duration.ofMillis`; **negative → `null`**, and it does *not* fall back to the
  global); otherwise it returns the global property.
- in `filter(...)` the **only** guard is `if (responseTimeout != null)`, then
  `.timeout(responseTimeout, ...)` mapped to 504. No `isZero()`, no `isNegative()`, no `> 0`.

So `0s` bound to a non-null `Duration.ZERO` and was applied to every route. Reproduced on demand:
a plain `GET /api/v1/exams` through the gateway returned **504 in 0.14 s**.

Three different spellings of "off" collide in this one feature, which is how the mistake happened
and is worth remembering: **global = absent, per-route = negative, and `0s` = a real
zero-millisecond budget.**

**Traps found along the way, all now in comments in the file:**

- **`-1` must be a bare number.** The metadata key is read with `Long.parseLong` and never passes
  through Spring's `Duration` converter. `-1s` throws `NumberFormatException`, **the filter
  catches and swallows it**, and the 10 s global applies instead. It would look like success
  until a stream reached ten seconds — i.e. it would be found in the demo. `GatewayRouteConfigTest`
  asserts the value `isInstanceOf(Integer.class)` for exactly this reason.
- **`connect-timeout` is an `Integer` of millis, not a `Duration`.** `2s` does not parse there.
  The two keys sit two lines apart and take different types.
- **`management.endpoints.web.exposure.include: health,info,gateway` does nothing for `gateway`.**
  Measured on 4.1.9: the endpoint does not appear in `/actuator`, and `/actuator/gateway/routes`
  404s **even with `management.endpoint.gateway.enabled=true`**. So do not plan to inspect route
  order through the actuator — I did, and it cost twenty minutes. The silver lining is that the
  endpoint's write operations (`POST /actuator/gateway/refresh`,
  `DELETE /actuator/gateway/routes/{id}`) are therefore **not** exposed unauthenticated on the
  public port, which they would otherwise have been.
- **`pkill -f` in Git Bash does not reliably kill a `java -jar` started from Git Bash.** It
  silently matched nothing, the JVM kept the jar open, and the next `mvn verify` failed with
  `Unable to rename ...jar to ...jar.original`. Use
  `Get-CimInstance Win32_Process -Filter "Name='java.exe'"` and `Stop-Process -Id`. This is the
  same failure class as §4.11 — a Maven plugin losing a filesystem race to a stray JVM.

- **Merging your own PR needs `--admin`, and that is by design here.** `main` requires 1
  approving review *with* "Require review from Code Owners", `.github/CODEOWNERS` makes Amine the
  sole owner of `*`, and GitHub forbids authors approving their own PR — so every PR of his is
  `BLOCKED` until admin enforcement is bypassed. `enforce_admins` is deliberately off for exactly
  this, and the CODEOWNERS comment says so. Note for the report: that workaround switches
  protection off for the person who merges most often, which is close to switching it off
  outright. A second code owner, or per-directory CODEOWNERS entries pointing at each service's
  owner, would give real review coverage *and* let protection stay on for everyone.

---

### 4.11 Abedorahmen's protoc error — the requested fix was declined, with evidence

He reported `Unable to clean up temporary proto file directory in target/protoc-dependencies` on
`main` and asked for `<clearOutputDirectory>false</clearOutputDirectory>` in exam-service's
protobuf-maven-plugin. **Declined, and no pom change was made.** Recorded here so nobody
re-litigates it:

- for plugin **0.6.1**, `clearOutputDirectory` governs `outputDirectory`
  (`target/generated-sources/protobuf/java`). The error names `target/protoc-dependencies`, which
  is `temporaryProtoFileDirectory` — documented as *"always cleaned during execution"*, with **no
  flag conditioning it**. The requested parameter governs a different directory.
- it would also stop the plugin clearing generated sources, leaving stale stubs behind whenever a
  message is renamed or removed in `contracts/`.
- the likely source of the confusion is ours: `exam-service/pom.xml:222` genuinely contains
  `<clearOutputDir>false</clearOutputDir>` — but that is **jaxb2-maven-plugin** in the
  `soap-contract` profile, a similarly-named parameter on a different plugin, 40 lines below.
- it is not exam-service's pom: `session-service/pom.xml` carries an identical protobuf 0.6.1
  block against the same `contracts/proto`, and both services' `target/protoc-dependencies` built
  fine here with the poms unchanged.

Diagnosis sent: a **Windows file lock**, with a request for `mvn -e` output, whose wrapped
`IOException` names the exact undeletable file. Corroborated by accident the same hour — see the
`pkill` trap in §4.10, where a stray JVM made a Maven plugin fail a rename under `target/`. If it
turns out to be systemic rather than one machine, the correct knob is
`<temporaryProtoFileDirectory>`.

**Unrelated drift noticed while in there, nobody's blocker:** exam-service pins protoc `3.25.3` /
protoc-gen-grpc-java `1.63.0`, session-service pins `3.25.1` / `1.60.0`, against the same protos.

**Ready to send** (kept here because the draft lived only in a chat session, and the diagnosis
above is no use to him without the message). Not yet sent as of this writing:

> Hi Abedorahmen — I dug into this and the pom isn't the cause, so I'd rather not make that
> change. Here's what I found.
>
> `clearOutputDirectory` controls `target/generated-sources/protobuf/java` — the folder the
> plugin *writes stubs into*. Your error is about `target/protoc-dependencies`, which is a
> different parameter, `temporaryProtoFileDirectory`. That's the scratch folder where protoc
> unpacks `.proto` files out of dependency jars, because protoc can't read inside an archive.
> The 0.6.1 docs describe it as "always cleaned during execution" — there's no flag that turns
> that off. So `clearOutputDirectory=false` wouldn't touch the delete that's failing, and it
> would also leave stale stubs behind whenever a message gets renamed in `contracts/`.
>
> I think the mix-up is my pom's fault for being confusing: line 222 really does say
> `<clearOutputDir>false</clearOutputDir>`, but that's the **jaxb2** plugin in the
> `soap-contract` profile — a similarly-named parameter on a different plugin, 40 lines below
> the protobuf one. Easy to land on.
>
> Two more things that point away from config: `session-service/pom.xml` has the identical
> protobuf 0.6.1 block against the same `contracts/proto`, so you'd be hitting this in your own
> module too; and both services' `target/protoc-dependencies` built fine on my machine today
> with the poms unchanged.
>
> **First, the quickest thing:** do you actually need exam-service compiled? The services are
> separate Maven projects with no dependency between them, so if you're working on
> session-service you can just build yours and skip this entirely:
> `mvn -f session-service/pom.xml verify`. If you were building exam-service only to check the
> merge, `main` is green — I ran it today.
>
> If you do need it, this reads like a **Windows file lock**. Could you send me:
>
> ```
> mvn -e -f exam-service/pom.xml clean compile
> ```
>
> The `-e` stack trace's `Caused by: java.io.IOException` names the exact file it couldn't
> delete, which tells us what's holding it. Without that we're both guessing.
>
> Meanwhile, cheapest first:
> - Close IntelliJ/Eclipse and rebuild from a plain terminal — auto-import and re-indexing keep
>   handles on `target/`.
> - `Get-Process java` — a leftover `spring-boot:run` is the usual culprit. Bit me twice this
>   week, including once an hour ago. Note `pkill` from Git Bash does *not* reliably kill these;
>   use `Stop-Process -Id <pid> -Force`.
> - Add a Defender (or whatever AV you run) exclusion for the repo folder.
> - If the repo is under OneDrive/Dropbox, pause syncing — sync clients lock files mid-write.
> - If none of that works, reboot. It always clears the handle, and it beats losing an evening.
>
> If it turns out to be systemic rather than just your machine, the right knob is
> `<temporaryProtoFileDirectory>` and I'll add it — just want the stack trace first so we're
> fixing the real thing.

**Honest assessment of whether that is enough for him:** it settles the *diagnosis* and it hands
him a way around the problem today (build only session-service), but it does **not** fix his
build. If he genuinely needs exam-service compiled and none of the five remedies frees the
handle, he will come back still blocked, and the next move is his `mvn -e` output — the wrapped
`IOException` names the file, and that is the only thing that turns this from guesswork into a
fix. Do not add `<temporaryProtoFileDirectory>` before seeing it; relocating the temp folder
outside `target/` would also put it beyond the reach of `mvn clean`.

### 4.12 Every unmapped URL in exam-service answered 500 (mine)

Found by clicking "Watch" on the new teacher page, which exists to prove the page degrades when
Raid's `GET /exams/{id}/events` is absent. Expected a bare 404; got **`feed: error 500`**.

`ApiExceptionHandler` deliberately does not extend `ResponseEntityExceptionHandler` — its class
javadoc argues the case, and the argument still holds. The unnoticed cost: nothing pre-mapped
Spring's own exceptions, so `NoResourceFoundException` fell through to
`@ExceptionHandler(Exception.class)` and came back **500 with no `code`**. Confirmed to be
general, not one endpoint:

| Request | Was | Now |
|---|---|---|
| `GET /api/v1/exams/{id}/events` (not deployed) | 500 | 404, no `code` |
| `POST /api/v1/sessions/{sid}/activity` (not deployed) | 500 | 404, no `code` |
| `GET /api/v1/nonsense` | 500 | 404, no `code` |
| `DELETE /api/v1/exams` (POST-only path) | 500 | 405 |

Two things were broken by it. A client could not distinguish "that endpoint is not deployed yet"
from "this service is faulty" — which is exactly the distinction both web pages feature-detect
on, and the reason they were written to read a 404 *without* a `code` as "not deployed". And
every mistyped URL logged a full stack trace at ERROR, so a URL scan would fill the log.

**The fix is one `instanceof`, not a list of exceptions.** Spring 6 marks every exception that
carries a meaningful status with `ErrorResponse`, so the catch-all now asks for the status the
exception already meant and only falls back to 500 when there is none. 404/405/406/415 are all
restored without naming them, and the flat-file design the javadoc defends is untouched. Logged
at `warn` without a trace, and the `detail` is written locally rather than taken from
`e.getMessage()`, which would echo the requested path back ("No static resource exams/…").

Guarded by `RestApiIntegrationTest.UnmappedPaths` — three tests, including the explicit
assertion that an unmapped 404 carries **no** `code`, the inverse of what `codeOf()` demands of
the 14 documented errors. No unit test can see any of this; MockMvc is the cheapest thing that
can.

One mistake worth recording: the 405 test first used `DELETE /exams/{id}` and asserted 405. It
failed with **204** — that path has a `@DeleteMapping`, so the test was deleting an exam. The
collection path `/exams` is POST-only and is the right target.

### 4.13 `mvn verify` could not reach Docker, and the error named the wrong thing

The new integration test failed with `Could not find a valid Docker environment. Please check
configuration` while Docker Desktop was running, `docker compose ps` showed seven healthy
containers and `postgres:16-alpine` was already pulled locally.

The message is misleading. Testcontainers probes each connection strategy, catches *any*
exception, and collapses them all into that one sentence — so a reachable daemon returning an
error reads identically to no daemon at all. The real response was **`400 Bad Request` with an
empty `Info` body**: Spring Boot 3.3.13 manages Testcontainers 1.19.x, whose bundled docker-java
negotiates **Docker API 1.32**, and this engine (Docker Desktop 29.9.2) reports
`MinAPIVersion 1.40`.

Proved with the CLI rather than inferred — `DOCKER_API_VERSION=1.32 docker info` reproduces the
same empty 400, `DOCKER_API_VERSION=1.44 docker info` prints the server version.

Two dead ends on the way, both worth not repeating:
- **`DOCKER_HOST` is not the problem.** The active context is `desktop-linux`
  (`npipe:////./pipe/dockerDesktopLinuxEngine`) and a `Test-Path` on the legacy
  `docker_engine` pipe returns `False`, so the socket looks like the obvious suspect. It is
  not: the npipe strategy reached a daemon and got the 400. `Test-Path` is simply unreliable
  on named pipes.
- **`DOCKER_API_VERSION` does nothing here.** docker-java reads the property `api.version`
  (`DefaultDockerClientConfig`); the environment variable is the CLI's, not the library's.

Fixed in `exam-service/pom.xml` by pinning `api.version=1.40` in Surefire's
`systemPropertyVariables`, so `mvn -f exam-service/pom.xml verify` — the command `CLAUDE.md`
documents — works with no flag and no machine-specific file. 1.40 rather than something newer
because it is this engine's own declared minimum and has shipped since Docker 19.03, so it
cannot be too new for a teammate. A classpath `testcontainers.properties` or a committed
`DOCKER_HOST` was rejected: both would hardcode one machine's setup into the repo.

---

## 5. Decisions and why

**Sole-approver model.** `.github/CODEOWNERS` is `*  @amine-salem`, with
`require_code_owner_reviews: true`, `required_approving_review_count: 1` and
**`enforce_admins: false`**. Teammates can submit reviews, but only Amine's approval satisfies
the gate. Consequence: **teammate PRs merge on his approval with no `--admin`; his own PRs need
`--admin`**, because GitHub forbids self-approval and he is the only valid approver.

**Merge commits only, never squash.** §7 grades each person from Git history, so individual
commits must stay attributable. Every merge on `main` has two parents.

**Contract-first.** Contracts are written and merged before the code, and are additive-only
afterwards (§6.1). SOAP and gRPC contracts literally compile into Java at build time, so if a
teammate renames a field, dependent services **fail to build** instead of failing at runtime
against a mismatched wire format.

**jaxb2 lives in a self-activating Maven profile.** `exam-service/pom.xml` has a `soap-contract`
profile activated by `<exists>` of `contracts/soap/registrar.xsd`. jaxb2 fails when pointed at
a folder with no schema, and §4.1 says nobody but Amine edits that pom — so rather than a skip
flag someone must remember to remove, the profile switches itself on when Talel's contract
lands. **It worked:** PR #6 merged the real XSD and the next build generated 11 classes with no
pom edit.

**`server.servlet.context-path: /api/v1` on exam-service**, because the frozen OpenAPI declares
*both* its servers with that prefix (through the gateway on 8080, and direct on 8081). The
prefix therefore belongs to the service, which is why the gateway route carries **no
`StripPrefix`** — stripping it would 404 every endpoint. Side effect: actuator and Swagger move
under the prefix too.

**Gateway timeouts: `10s` global, `-1` per live route.** ~~`response-timeout: 0s`~~ — the
original reasoning here was right about the problem and wrong about the fix, and the fix was
actively harmful. Two endpoints are SSE streams held open for a whole exam, and a default timeout
would sever them; since §6.5 has the page reconnect automatically, the symptom would look like
flaky networking rather than a config default. All true. But `0s` does not mean "disabled" —
it means a zero-millisecond budget, and it was applied to *every* route. The supported way to
exempt a stream is a negative `response-timeout` in that route's `metadata`, which is what §7
item 9 asked for all along. Full post-mortem in §4.10.

**Root build context for every Dockerfile.** exam-service and session-service read
`../contracts`, so the context must be the repo root or code generation silently produces
nothing.

**`EXAM_DB_PASSWORD` has no default** (§4): an unset password must fail loudly at startup rather
than fall back to something guessable.

**Fakes are `@Profile("fake")`.** `FakeEligibilityPort` refuses `S002` (`FEES_UNPAID`) and
`S003` (`STUDENT_NOT_ENROLLED`) to match the §6.9 seed exactly, so swapping in Talel's real
adapter changes nothing observable. `FakeSessionPort`'s streams are **deliberately inert** — a
fake that emitted ticks would make the page look finished and then behave differently against
the real service.

**No `@SpringBootTest` in exam-service.** `data-jpa` + `postgresql` means Spring needs a real
`DataSource` to start a context, so a smoke test would demand Docker at build time.

**Merged PR #14 and repaired it afterwards**, rather than a review round trip, because the
deadline is the next day. All findings are recorded on the PR so the review trail survives.

---

## 6. Environment gotchas — read before building

~~**Two JDKs are installed and Maven defaults to 21.** Every build needs `export JAVA_HOME=…`~~
— **stale as of 7 Dec.** `JAVA_HOME` is set machine-wide to JDK 17 and `mvn -v` reports
17.0.21.1 in both Bash and PowerShell. No export needed. Two JDKs *are* installed, so if a build
ever reports 21, set it for that shell:

```bash
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-17.0.21.10002-hotspot"
```

Building on 21 would *hide* the Java 17 restrictions the project is pinned to (see 4.1, switch
patterns).

**Three host ports are already taken, and two of them will break the demo:**

- **8080 — Oracle XE's TNS listener** (`TNSLSNR`, service `OracleXETNSListener`,
  Running/Automatic). This is the PID 5744 that answered `401`. `docker compose` maps 8080 for
  the gateway, so **it will collide on every boot.** Stop the service before the demo (needs
  admin) or remap the host port.
- **8081 — Apache `httpd`** (XAMPP/WAMP-style install). exam-service's own port. A local
  `spring-boot:run` must pass `--server.port=<other>`; under compose it only matters if 8081 is
  published.
- **27017 — a native MongoDB**, database `session-db`. It made `session-service`'s non-hermetic
  test pass here and fail everywhere else - **and since 16:50 on 7 Dec it fails here too.** Full
  diagnosis and the one-line fix in §4.9.

**Running exam-service against a real database, without compose.** Compose keeps `exam-db`
unpublished on purpose (§6.9 "closed"), so a host-run service cannot reach it. Use a throwaway
container instead — it touches no shared file and no compose project:

```bash
docker run -d --name examflow-schemacheck \
  -e POSTGRES_DB=examflow -e POSTGRES_USER=examflow -e POSTGRES_PASSWORD=verify_only \
  -p 55432:5432 postgres:16-alpine

EXAM_DB_HOST=localhost EXAM_DB_PORT=55432 EXAM_DB_NAME=examflow \
EXAM_DB_USER=examflow EXAM_DB_PASSWORD=verify_only \
  mvn -ntp -f exam-service/pom.xml spring-boot:run \
      -Dspring-boot.run.profiles=fake -Dspring-boot.run.arguments=--server.port=18081
```

Reaching `Started ExamServiceApplication` **is** the schema check: Flyway runs, then
`ddl-auto: validate` audits every mapping, both before the web server starts. Remember to
`docker rm -f examflow-schemacheck` afterwards.

**Two traps when doing this, both of which cost time on 7 Dec:**

- **A failed `spring-boot:run` does not always kill the previous one.** If a restart reports
  "Port … already in use", the *old* JVM is still serving — and your next request tests the **old
  code**. Check with `Get-NetTCPConnection -LocalPort <port> -State Listen` and
  `Stop-Process -Id <pid> -Force` before concluding a fix did not work.
- **Git Bash mangles non-ASCII in `curl -d`.** Sending `{"text":"  SÔAP  "}` inline produced
  `Invalid UTF-8 middle byte 0x41` and a 400 that looked like a validation bug. Put the body in a
  UTF-8 file and use `--data-binary @file`.

- **Docker Desktop must be started by hand** (`Start-Process "C:\Program Files\Docker\Docker\Docker Desktop.exe"`,
  then wait for `docker info` to succeed). `docker compose` has still **never** been run on this
  project — only standalone containers. Whoever finishes the compose file will be debugging it
  for the first time.
- **`.env` must exist before any compose command** — compose uses required-variable syntax
  (`${EXAM_DB_NAME:?…}`) and fails fast without it. `cp .env.example .env`. It is gitignored;
  `EXAM_DB_PASSWORD` has no default by design (§4).
- Use `MSYS_NO_PATHCONV=1` for any `git show <ref>:<path>`.
- Build one service: `mvn -f <service>/pom.xml verify`. Add `-ntp` to silence download spam.
- Everything: `docker compose up --build` — **does not work yet**, see 3.1.

---

## 7. Quick reference

```bash
# verify everything (JAVA_HOME is already JDK 17 machine-wide — see section 6)
for m in exam-service session-service registrar-service api-gateway; do
  mvn -ntp -f $m/pom.xml verify
done

# merge a teammate's PR (your approval satisfies CODEOWNERS)
gh pr review <n> --approve --body-file <file>
gh pr merge <n> --merge

# merge your own PR (self-approval is impossible, so override)
gh pr merge <n> --merge --admin
```

**Commit format:** `type(scope): what you did` — `contract/`, `feat/`, `chore/`, `docs/`,
`fix/` branch prefixes.

**Never commit:** `.env`, `target/`, generated code, IDE files, this file. No password gets a
default in `application.yml`. `.env` **is** gitignored; this file and the three
`*_Git_Workflow_v1.pdf` files are **not**, so stage with explicit paths, never `git add -A`.

**Ports:** gateway 8080 · exam 8081 · session 9090 gRPC + 8082 · registrar 8083 · Postgres 5432
(not published) · Mongo 27017. **8080, 8081 and 27017 are already occupied on this machine —
see section 6 before running anything.**

**Key files:** `contracts/errors.md` (the 14 codes) ·
`exam-service/.../port/ErrorCode.java` (the same 14 as an enum with `httpStatus()`) ·
`exam-service/.../port/` (3 ports, 12 exceptions, 2 fakes) ·
`exam-service/.../submission/AnswerCollectionMappingTest.java` (why `referencedColumnName`
must stay — §4.8) ·
`docs/diagrams/ports.excalidraw` (the ports-and-adapters picture) ·
`docs/abdorahmen-report.md` (Abedorahmen's final-report section; yours is not written).
