# ExamFlow

Online exam system built as Spring Boot microservices that deliberately speak **three different
protocols** — REST, SOAP and gRPC — behind a single HTTP gateway. A university SOA assignment;
the full specification is `docs/ExamFlow_Team_Work_Plan_v1.1.pdf`.

A student opens one page, is checked for eligibility over SOAP, sits an exam whose clock is kept
by a gRPC service, answers questions over REST, is watched for tab-switching and pasting over a
second gRPC service, and is graded the moment the clock runs out — whether or not the browser is
still open. The grade is then published back to the registrar over SOAP.

## The services

| Service | Container port | Protocol | Store | Owner |
|---|---|---|---|---|
| `api-gateway` | 8080 | HTTP, routes `/api/v1/**`, serves the web page | — | Amine |
| `exam-service` | 8081 | REST (context path `/api/v1`) | PostgreSQL | Amine |
| `session-service` | 9090 gRPC, 8082 actuator | gRPC | MongoDB | Abedorahmen |
| `registrar-service` | 8083 | SOAP | PostgreSQL | Talel |
| `exam-simulator` | — | demo client, REST + gRPC | — | Raid |

`exam-simulator` only runs when you ask for it — see [Fake students](#fake-students-for-the-demo).

### How one request flows

```
browser ──HTTP──> api-gateway ──HTTP──> exam-service ──SOAP──> registrar-service  (eligibility,
                                             │                                      publish grade)
                                             └──gRPC──> session-service           (the clock,
                                                                                   anti-cheat)
```

`exam-service` owns the exam, the questions and the grade. It owns no clock: `session-service`
holds every live session in MongoDB and streams one `tick` per second over gRPC, which
`exam-service` re-publishes to the browser as Server-Sent Events. **The page never counts down
locally** — if ticks stop, the displayed number freezes, which is the honest signal.

## Prerequisites

- Docker Desktop (running)
- JDK 17
- Maven 3.9+

Nothing else: there is no aggregator pom, no npm, no build step for the web page.

There is **no CI** in this repository. Every check below was run by hand; see
`docs/PR-REVIEW-CORRECTIONS.md` for what was verified and how.

## Quick start

```powershell
Copy-Item .env.example .env
```

Edit `.env` and set the three passwords. Keep them to letters, digits and underscores — the
MongoDB password is inserted into a connection URL, where `@` or `/` would break it.

```powershell
docker compose up --build
```

Seven containers come up in dependency order: three databases, then `registrar-service` and
`session-service`, then `exam-service`, then `api-gateway`. Each waits for its own database to
report *healthy* first, so the first `up` takes a few minutes while the images build.

One dependency is deliberately looser: `exam-service` waits only for `session-service` to
*start*, not to be healthy, because its gRPC channel connects lazily. If session-service is
slow or down, `exam-service` still starts and answers `503 SESSION_SERVICE_UNAVAILABLE` with a
`Retry-After` header, which is the documented behaviour — far better than refusing to boot.

Then open **http://localhost:8080/**.

> **If the build fails with `Premature end of Content-Length delimited message body`**, that is
> Maven losing its connection part-way through a download, not a problem with the code. Just run
> the same command again: every image build mounts a shared Maven cache, so a retry resumes from
> what already downloaded instead of starting over.

### If port 8080 is already taken

The first `up` fails to bind if something else holds the port, and on a developer machine
something usually does — on the machine this was written on, **8080 is Oracle XE's TNS listener
and 8081 is Apache httpd**. Both published ports are overridable, so add to `.env`:

```
GATEWAY_PORT=18080
EXAM_SERVICE_PORT=18081
```

and the pages move to `http://localhost:18080/`. `SESSION_GRPC_PORT` (9090) and
`SESSION_HTTP_PORT` (8082) work the same way. Container-internal ports never change, so no
service configuration depends on this.

## URLs

With the defaults (substitute your own `GATEWAY_PORT` / `EXAM_SERVICE_PORT`):

| What | URL |
|---|---|
| Student page | http://localhost:8080/ |
| Teacher page | http://localhost:8080/teacher.html |
| Swagger UI | http://localhost:8081/api/v1/swagger-ui.html |
| OpenAPI (generated) | http://localhost:8081/api/v1/v3/api-docs.yaml |
| Registrar WSDL | http://localhost:8083/ws/registrar.wsdl |
| Gateway health | http://localhost:8080/actuator/health |
| exam-service health | http://localhost:8081/api/v1/actuator/health |

The student page needs an exam id, and the frozen contract has no "list exams" operation on
purpose. Create an exam on the **teacher page** — it prints the id and a ready-made student
link.

## The demo, end to end

Everything below is clicking, no shell. About five minutes.

1. **Open the teacher page**, http://localhost:8080/teacher.html. Leave the defaults (`SOA101`
   matters — see [Known gaps](#known-gaps)), set *Opens in* to `15` seconds and *Duration* to
   `5` minutes, and press **Create**. It prints the exam id and three student links.

2. **Start watching.** The id is already in the *Live monitoring* box; press **Watch**. The pill
   turns `feed: live`. Mistype a character in the id first if you want to see the page tell a
   real unknown exam (`404 EXAM_NOT_FOUND`) from an endpoint that is not deployed.

3. **Try the two refusals.** Open the **S002** link and press Start: `403 FEES_UNPAID`. Then
   **S003**: `403 STUDENT_NOT_ENROLLED`. Neither is faked — both answers come from
   `registrar-service` over SOAP, out of its own seeded database.

4. **Sit the exam as S001.** The chronometer starts moving: that is one `tick` per second,
   arriving over gRPC from `session-service` and re-published as SSE. The pills read
   `stream: live` and `activity: reporting`. Answer a few questions — each shows its own *saved*
   timestamp.

5. **Cheat.** Switch to another tab and back twice: a warning banner appears. Twice more, or
   paste anything into a text answer, and an **alert row appears on the teacher page** — the
   browser posts activity to `exam-service`, which forwards it over gRPC to `session-service`,
   which decides and broadcasts back out.

6. **Open the same S001 link in a second tab.** Both tabs show the same second. Close one; the
   other keeps ticking.

7. **Pull the plug.**

   ```powershell
   docker compose stop session-service
   ```

   The chronometer **freezes** — it never counts down locally, because a frozen number is the
   honest signal — and the page says it is reconnecting. Start it again and ticks resume on
   their own within about twenty seconds.

8. **Hand in**, and the grade appears immediately. Within another five seconds it is published
   to the registrar over SOAP; confirm it landed in the registrar's own database:

   ```powershell
   docker compose exec registrar-db psql -U registrar -d registrar -c "SELECT * FROM published_grade;"
   ```

9. **Let one expire instead.** Start a new exam with a 1-minute duration, close the browser
   entirely, and come back after a minute: the submission is `EXPIRED` and already graded.
   Nothing was listening — `SubmissionExpiryJob` sweeps server-side.

10. **Let the fake students loose.** With the teacher page watching, run the simulator from
    [Fake students](#fake-students-for-the-demo). Alerts from the cheater start arriving within
    seconds.

## The same thing from a shell

Everything below goes through the gateway, exactly as the browser does. Substitute your own
`GATEWAY_PORT` if you changed it.

### PowerShell

Use `Invoke-RestMethod`, not `curl.exe`. Windows PowerShell 5.1 mangles the backslash-escaped
quotes a JSON body needs when passing them to a native executable — `curl.exe -d "{\"a\":1}"`
comes back `400 VALIDATION_FAILED: the request body could not be read`. `ConvertTo-Json` avoids
the quoting problem entirely.

```powershell
$g = 'http://localhost:8080/api/v1'

# 1. Create an exam that opens in 30 seconds. opensAt MUST be in the future.
$body = @{
    title           = 'SOA mid-term'
    courseCode      = 'SOA101'
    opensAt         = (Get-Date).ToUniversalTime().AddSeconds(30).ToString('yyyy-MM-ddTHH:mm:ssZ')
    closesAt        = (Get-Date).ToUniversalTime().AddHours(3).ToString('yyyy-MM-ddTHH:mm:ssZ')
    durationMinutes = 3
} | ConvertTo-Json
$exam = Invoke-RestMethod -Method Post -Uri "$g/exams" -ContentType application/json -Body $body
$exam.id, $exam.status        # PLANNED until opensAt passes

# 2. Add a question. `correct` is accepted here and never returned again.
$q = @{
    type    = 'QCM_SINGLE'
    text    = 'Which of these is a goal of SOA?'
    points  = 2
    choices = @(
        @{ label = 'Loose coupling'; correct = $true },
        @{ label = 'Tight coupling'; correct = $false }
    )
} | ConvertTo-Json -Depth 5
Invoke-RestMethod -Method Post -Uri "$g/exams/$($exam.id)/questions" `
    -ContentType application/json -Body $q

# 3. Read it back and confirm the answer key is absent.
$exam = Invoke-RestMethod -Uri "$g/exams/$($exam.id)"
$exam.questions[0].choices[0].PSObject.Properties.Name   # id, label - never `correct`

# 4. Once status is OPEN, sit it as S001.
$me      = @{ 'X-Student-Id' = 'S001' }
$sitting = Invoke-RestMethod -Method Post -Uri "$g/exams/$($exam.id)/start" -Headers $me
$sitting.sessionId, $sitting.endsAt

# 5. Answer, then hand in.
$qid = $exam.questions[0].id
$ans = @{ choiceIds = @($exam.questions[0].choices[0].id) } | ConvertTo-Json
Invoke-RestMethod -Method Put -Uri "$g/sessions/$($sitting.sessionId)/answers/$qid" `
    -Headers $me -ContentType application/json -Body $ans      # 204, no content

$result = Invoke-RestMethod -Method Post -Uri "$g/sessions/$($sitting.sessionId)/submit" -Headers $me
$result.grade20, $result.status                                 # 20.00, SUBMITTED

Invoke-RestMethod -Uri "$g/students/S001/results"
```

To watch the clock, use `curl.exe` — `Invoke-RestMethod` buffers and never returns on a stream:

```powershell
curl.exe -N "http://localhost:8080/api/v1/sessions/<SESSION_ID>/events?studentId=S001"
```

One `tick` arrives per second, straight from session-service.

### bash (Git Bash, macOS, Linux)

```bash
G=http://localhost:8080/api/v1
OPENS=$(date -u -d '+30 seconds' +%Y-%m-%dT%H:%M:%SZ)
CLOSES=$(date -u -d '+3 hours' +%Y-%m-%dT%H:%M:%SZ)
BODY="{\"title\":\"SOA mid-term\",\"courseCode\":\"SOA101\",\"opensAt\":\"$OPENS\",\"closesAt\":\"$CLOSES\",\"durationMinutes\":3}"

curl -s -X POST $G/exams -H 'Content-Type: application/json' -d "$BODY"

curl -i -X POST $G/exams/<EXAM_ID>/start -H 'X-Student-Id: S001'
curl -N "$G/sessions/<SESSION_ID>/events?studentId=S001"
curl -i -X POST $G/sessions/<SESSION_ID>/submit -H 'X-Student-Id: S001'
```

### Seed students, for demonstrating refusals

| Id | Registrar says | Result of `start` |
|---|---|---|
| `S001` | enrolled, fees paid | `201 Created` |
| `S002` | fees unpaid | `403 FEES_UNPAID` |
| `S003` | not enrolled | `403 STUDENT_NOT_ENROLLED` |

Errors are RFC 7807 `application/problem+json` and every one of the 14 documented errors carries
a `code`. **Branch on `code`, never on `detail`** — `detail` is prose and may change. A path no
controller claims answers `404` *without* a `code`, which is how the web page tells "not
deployed yet" from "no such exam".

## Building and testing one service

There is no aggregator pom. Each service builds on its own:

```powershell
mvn -f exam-service/pom.xml verify
```

That runs 203 tests. Eighteen of them are a full REST integration test that starts a **real
PostgreSQL via Testcontainers**, so Docker must be running — `mvn verify` is the only command
here that needs it.

All five projects, and what each run should report:

| Command | Tests |
|---|---|
| `mvn -f exam-service/pom.xml verify` | 203 |
| `mvn -f session-service/pom.xml verify` | 19 |
| `mvn -f registrar-service/pom.xml verify` | 16 |
| `mvn -f api-gateway/pom.xml verify` | 3 |
| `mvn -f exam-simulator/pom.xml verify` | 2 |

> **`session-service` tests fail while the stack is running.** `SessionIntegrationTest` starts a
> real gRPC server on the fixed port **9090**, which the `session-service` container already
> holds, so you get two context-load failures that look nothing like a port clash. Run
> `docker compose down` first, or stop that one container.

> **If Testcontainers reports "Could not find a valid Docker environment"** while Docker is
> plainly running: the message is misleading. Spring Boot 3.3 manages Testcontainers 1.19, whose
> bundled docker-java negotiates Docker API 1.32, and Docker Engine 29 raised its minimum to
> 1.40 — so the daemon answers `400` and Testcontainers reports it as "no Docker". The fix is
> already committed (`exam-service/pom.xml` pins `api.version` for Surefire); this note is here
> for whoever meets the same error in another service.

Code is generated from `contracts/` at build time — protobuf stubs for
gRPC, JAXB classes for SOAP — and generated sources are never committed.

## Spring profiles

`exam-service` talks to two other services, and either can be faked independently:

| Profile | Eligibility (SOAP) | Session (gRPC) | Use for |
|---|---|---|---|
| *(none)* | real | real | **what Docker Compose runs.** The complete system |
| `fake-registrar` | fake | **real** | fallback if the SOAP leg misbehaves; keeps real ticks |
| `fake-session` | real | fake | working on the registrar adapter without session-service |
| `fake` | fake | fake | unit and integration tests, no network at all |

`fake` is a profile *group* that activates both members, so it keeps its original meaning. Note
that a group expands **downward only**: activating `fake-registrar` does *not* activate `fake`.

Compose sets no profile at all, so every leg is real. To fall back, put

```
SPRING_PROFILES_ACTIVE=fake-registrar
```

in `.env` and restart. Do **not** use plain `fake` there: it also replaces the gRPC adapter with
an inert stand-in, so the page would never receive a tick.

Two things prove the real paths are in use rather than the fakes:

- **A moving chronometer** — the fake session port never ticks.
- **Rows in `eligibility_snapshot`** — only the real SOAP adapter writes that table:

  ```powershell
  docker compose exec exam-db psql -U examflow -d examflow -c "SELECT * FROM eligibility_snapshot;"
  ```

## Fake students, for the demo

`exam-simulator` drives fake students through the whole flow, one of them a deliberate cheater
who pastes and switches tabs. It sits behind the `demo` profile, so a plain `docker compose up`
never starts it:

```powershell
docker compose --profile demo run --rm exam-simulator --exam-id=<id> --students=3 --cheaters=1
```

Students are `S101`, `S102`, … (all seeded as enrolled), and the **first** `--cheaters` of them
cheat. Open the teacher page on the same exam id first and the alerts appear as they happen.

## Known gaps

- **`serverTime` is always `null`** on the `tick` payload: `session-service`'s ticker never sets
  it, although the field exists in the proto and `SessionInfo` does set it. Harmless — the page
  renders `remainingMs` — and the chronometer label says so rather than hiding it.
- **Recovery from a `session-service` restart is not instant.** The gRPC channel backs off
  exponentially after repeated failures, so the first reconnection attempt or two still answer
  `503`. The page retries every 5 seconds and recovers on its own, typically within 20 seconds.
- **Auto-expiry latency is 2–6 seconds**, not a hard 5. The sweep runs on a 5-second
  `fixedDelay`, so worst-case detection is one full interval plus the grading work.
- **Only `SOA101` and `OLD100` exist as courses.** An exam on any other `courseCode` is graded
  normally but its grade is rejected by the registrar with `EXAM_PERIOD_CLOSED` and never
  retried. Use `SOA101`. (`OLD100` exists to demonstrate the rejection.)
- **No CI.** Every check in this file is run by hand.

## Contracts

`contracts/` is shared by the whole team and **frozen additive-only**: changes need a PR that
every consumer approves.

The hand-written OpenAPI file is the contract. The `-generated` one beside it is a snapshot of
the running service, kept for comparison — it is written by exporting the live doc, never edited
by hand, and it is **not** authoritative. Refresh it with:

```powershell
curl.exe -s http://localhost:8081/api/v1/v3/api-docs.yaml -o contracts/openapi/exam-service-v1-generated.yaml
```

It lists 10 of the 12 operations in plan section 6.2; the two missing are the ones noted under
Known gaps.

| File | Defines |
|---|---|
| `contracts/openapi/exam-service-v1.yaml` | the REST API (hand-written, **authoritative**) |
| `contracts/openapi/exam-service-v1-generated.yaml` | what exam-service actually serves, exported from `/v3/api-docs.yaml` |
| `contracts/proto/session/v1/session.proto` | the gRPC session service |
| `contracts/proto/session/v1/monitoring.proto` | the gRPC monitoring service |
| `contracts/soap/registrar.xsd` | the SOAP eligibility types |
| `contracts/errors.md` | the 14 error codes and their HTTP statuses |
| `contracts/sse-events.md` | the five SSE event types |
