# ExamFlow error codes

Owner: Amine · Source: Cahier des charges [§3.1] and Team Work Plan v1.1 §6.6
Status: **contract** — once merged this file is additive only. New codes may be added;
existing codes are never renamed or removed without a `contract/…` PR approved by everyone.

Every error returned by `exam-service` uses the same body: Spring's `ProblemDetail`
(RFC 7807) plus one extra property, `code`. Clients branch on `code`, never on `detail`,
because `detail` is human text and may change.

---

## 1. The table

| HTTP | `code` | Meaning | Where it comes from |
|------|--------|---------|---------------------|
| **400** | `VALIDATION_FAILED` | The request body or parameters are invalid. | Bean Validation, before any business logic |
| **403** | `STUDENT_NOT_ENROLLED` | The student is not enrolled in the course. | SOAP fault detail from registrar-service |
| **403** | `FEES_UNPAID` | The student has not paid the fees. | SOAP fault detail from registrar-service |
| **403** | `NOT_SESSION_OWNER` | This session belongs to another student. | `X-Student-Id` mismatch, or gRPC `PERMISSION_DENIED` |
| **404** | `EXAM_NOT_FOUND` | No exam with that id. | exam-service |
| **404** | `QUESTION_NOT_FOUND` | No question with that id in that exam. | exam-service |
| **404** | `SESSION_NOT_FOUND` | No session with that id. | exam-service, or gRPC `NOT_FOUND` |
| **409** | `EXAM_NOT_EDITABLE` | The exam is no longer `PLANNED`, so it cannot be changed. | exam-service |
| **409** | `SESSION_ALREADY_EXISTS` | This student already has a different session for this exam. | gRPC `ALREADY_EXISTS` |
| **409** | `SESSION_CLOSED` | The session is closed; answers are no longer accepted. | gRPC `FAILED_PRECONDITION` |
| **422** | `OUTSIDE_EXAM_WINDOW` | The exam is `PLANNED` or `CLOSED` right now. | exam-service |
| **422** | `INVALID_ANSWER` | The answer does not fit the question type. | exam-service |
| **503** | `REGISTRAR_UNAVAILABLE` | registrar-service cannot be reached and no usable cached answer exists. | SOAP timeout / refusal / circuit open |
| **503** | `SESSION_SERVICE_UNAVAILABLE` | session-service cannot be reached. | gRPC `UNAVAILABLE` or `DEADLINE_EXCEEDED`, or circuit open |

**Both 503s always carry `Retry-After: 5`.** The browser does not retry a 503 by itself, so the
web page reads this header and reconnects on its own [§7.10].

---

## 2. Choosing between 400, 409 and 422

These three are easy to confuse. The rule we follow:

- **400** — the request could not be understood or is internally inconsistent.
  Missing `title`, a QCM with fewer than 2 choices, `opensAt` after `closesAt`.
  The client can fix it by changing the payload.
- **422** — the request was understood and is internally consistent, but it conflicts with
  reality. Starting an exam that has not opened yet. The payload is not the problem.
- **409** — the request conflicts with the *current state* of a resource, and that state may
  change. Editing an exam that has left `PLANNED`; answering after the session closed.

---

## 3. Body format

```json
{
  "type": "about:blank",
  "title": "Forbidden",
  "status": 403,
  "detail": "Student S002 has unpaid fees for SOA101",
  "code": "FEES_UNPAID"
}
```

Produced by a single `@RestControllerAdvice` in exam-service.
**Stack traces, SQL, SOAP envelopes and gRPC internals are never exposed** [§4.1].

A 503 additionally sets the header:

```
Retry-After: 5
```

---

## 4. How a protocol error becomes one of these codes

exam-service is the only place where three error vocabularies meet. The translation runs in
three steps, each owned by one person:

```
  SOAP fault / gRPC status        adapter            domain exception       @RestControllerAdvice
  ------------------------        -------            ----------------       ---------------------
  <RegistrarFault><code>     ->   Talel         ->   EligibilityDenied  ->  403 + that code
  PERMISSION_DENIED          ->   Abedorahmen   ->   NotSessionOwner    ->  403 NOT_SESSION_OWNER
  NOT_FOUND                  ->   Abedorahmen   ->   SessionNotFound    ->  404 SESSION_NOT_FOUND
  ALREADY_EXISTS             ->   Abedorahmen   ->   SessionConflict    ->  409 SESSION_ALREADY_EXISTS
  FAILED_PRECONDITION        ->   Abedorahmen   ->   SessionClosed      ->  409 SESSION_CLOSED
  UNAVAILABLE / DEADLINE_*   ->   Abedorahmen   ->   DependencyUnavail. ->  503 + Retry-After
  SOAP timeout / circuit open->   Talel         ->   DependencyUnavail. ->  503 + Retry-After
```

The shared exceptions live in `exam-service/…/port/`. **Adapters throw them; nothing else.**
A `StatusRuntimeException` or a `SOAPFaultException` must never leave an adapter — the business
code does not know those types exist.

> The SOAP client reads the code from the `<RegistrarFault><code>` detail element,
> **never** from the fault string [§6.4].

---

## 5. Per-endpoint error list

From §6.2. "Impl" is who writes the controller, not who owns this file.

| Endpoint | Errors | Impl |
|----------|--------|------|
| `POST /exams` | 400 | Amine |
| `GET /exams/{id}` | 404 | Amine |
| `PUT /exams/{id}` | 400, 404, 409 | Amine |
| `DELETE /exams/{id}` | 404, 409 | Amine |
| `POST /exams/{id}/questions` | 400, 404, 409 | Amine |
| `POST /exams/{id}/start` | 403, 404, 409, 422, 503 | Amine |
| `PUT /sessions/{sid}/answers/{qid}` | 400, 403, 404, 409, 422 | Amine |
| `POST /sessions/{sid}/submit` | 403, 404 | Amine |
| `GET /students/{id}/results` | — | Amine |
| `GET /sessions/{sid}/events` | 403, 404, 503 | Abedorahmen |
| `POST /sessions/{sid}/activity` | 400, 403, 404, 409, 503 | Raid |
| `GET /exams/{id}/events` | 404, 503 | Raid |

### Errors on a live stream (SSE)

Once a stream has started the HTTP status is already `200`, so a later failure cannot change it.
Instead the server sends an `unavailable` event carrying `retryAfterSec` and ends the stream;
the page reconnects itself [§6.5]. The 403/404/503 above apply only *before* the stream opens.
