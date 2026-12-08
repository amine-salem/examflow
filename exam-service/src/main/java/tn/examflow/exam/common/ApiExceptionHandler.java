package tn.examflow.exam.common;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.ExamFlowException;

/**
 * The one place an exception becomes an HTTP response (section 7 item 5, {@code errors.md}).
 *
 * <p>Every body is a {@code ProblemDetail} (RFC 7807) plus our own {@code code}, which clients
 * branch on instead of reading {@code detail}.
 *
 * <p><b>It does not extend {@code ResponseEntityExceptionHandler}</b> on purpose. That base class
 * pre-maps the Spring MVC exceptions, so adding {@code code} to them means overriding hooks and
 * fighting it for control of the body. Written out flat, every one of the mappings below is
 * visible in one file - which matters because the 14 codes are a frozen contract.
 *
 * <p><b>Why every handler returns a {@code ResponseEntity} with an explicit content type.</b> A
 * browser opens the SSE endpoint with {@code Accept: text/event-stream}, and that endpoint's
 * 403/404/503 are produced here. When an exception handler returns a bare object, Spring
 * re-negotiates the content type against the request's {@code Accept} header - and
 * {@code application/problem+json} does not satisfy {@code text/event-stream}, so the student
 * would get a <b>406 instead of the 403</b> the contract requires. Setting the content type on a
 * {@code ResponseEntity} skips negotiation entirely. No unit test can catch this; it needs a real
 * request.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Keeps a long validation message from becoming an unbounded response body. */
    private static final int MAX_DETAIL = 500;

    /**
     * 503, and the only handler that exists purely to add a header.
     *
     * <p>Spring dispatches to the most specific handler, so this wins over
     * {@link #handleExamFlow(ExamFlowException)} for this subtype. {@code Retry-After} is
     * mandatory on both 503s because a browser does not retry a 503 by itself - the page reads the
     * header and reconnects (section 6.6).
     */
    @ExceptionHandler(DependencyUnavailable.class)
    public ResponseEntity<ProblemDetail> handleUnavailable(DependencyUnavailable e) {
        log.error("{} - {}", e.code(), e.getMessage(), e);
        return problemResponse(e)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(e.retryAfterSeconds()))
                .body(problem(e));
    }

    /**
     * Every other business failure, all eleven of them, in one method.
     *
     * <p>The status comes from {@link ErrorCode#httpStatus()}, so there is no second table here to
     * drift away from {@code errors.md}. Adding a code to the enum needs no change in this class.
     */
    @ExceptionHandler(ExamFlowException.class)
    public ResponseEntity<ProblemDetail> handleExamFlow(ExamFlowException e) {
        log.warn("{} -> {} - {}", e.code(), e.httpStatus(), e.getMessage());
        return problemResponse(e).body(problem(e));
    }

    /** Bean Validation on a {@code @Valid @RequestBody}: the ordinary 400. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleBodyValidation(MethodArgumentNotValidException e) {
        return validationFailure(describe(e));
    }

    /** Bean Validation on a path variable or query parameter (Boot 3.2+ throws this one). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleParameterValidation(
            HandlerMethodValidationException e) {
        return validationFailure("a request parameter is invalid");
    }

    /** The same, for the programmatic validator path. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException e) {
        String detail = e.getConstraintViolations() == null ? "a request parameter is invalid"
                : e.getConstraintViolations().stream()
                        .map(ApiExceptionHandler::describe)
                        .collect(Collectors.joining("; "));
        return validationFailure(detail);
    }

    /**
     * A malformed UUID in the path.
     *
     * <p>Without this, Spring's own 400 would carry no {@code code}, and the contract makes
     * {@code code} required on every {@code ProblemDetail}. So a junk id would produce a body no
     * client could branch on.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return validationFailure("'" + e.getName() + "' is not in the expected format");
    }

    /**
     * Malformed JSON, or an unknown enum value.
     *
     * <p>The detail is a fixed string: Jackson's own message quotes the offending part of the
     * payload, and an answer key could be in there.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException e) {
        log.warn("unreadable request body: {}", e.getMostSpecificCause().getMessage());
        return validationFailure("the request body could not be read");
    }

    /** A missing {@code X-Student-Id}. */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ProblemDetail> handleMissingHeader(MissingRequestHeaderException e) {
        return validationFailure("header '" + e.getHeaderName() + "' is required");
    }

    /**
     * A client that walked away mid-stream. Not an error, and nothing to send.
     *
     * <p>Spring raises this when a write to an async response fails because the socket is gone -
     * a student closing the exam tab, every time. It extends {@code IOException}, so
     * {@code SessionEventsController} already catches it and completes the emitter; this handler
     * is the backstop for the paths that do not, and it exists because the alternative is the
     * catch-all printing a stack trace at ERROR for an entirely routine event.
     *
     * <p>Returns {@code void} deliberately: the response is finished, the connection is dead,
     * and a {@code ProblemDetail} written here would only raise a second broken pipe.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientGone(AsyncRequestNotUsableException e) {
        log.debug("async response no longer usable - the client disconnected: {}", e.getMessage());
    }

    /**
     * The catch-all, and the one place a Spring MVC exception keeps the status it meant.
     *
     * <p><b>Why the {@code ErrorResponse} branch exists.</b> Because this advice deliberately does
     * not extend {@code ResponseEntityExceptionHandler} (see the class javadoc), nothing pre-maps
     * Spring's own exceptions - so a request to a path no controller claims raised
     * {@code NoResourceFoundException}, fell in here, and came back as <b>500</b>. Every unmapped
     * URL therefore looked like a server fault: a client could not tell "that endpoint is not
     * deployed yet" from "this service is broken", and every mistyped URL wrote a stack trace to
     * the log. Spring 6 marks each exception that carries a meaningful status with
     * {@code ErrorResponse}, so one {@code instanceof} restores all of them - 404 for an unmapped
     * path, 405, 406, 415 - without naming them one by one, and the flat-file design survives.
     *
     * <p><b>No {@code code} on either branch, deliberately.</b> There is no 500 among the 14
     * codes, and inventing one would need a {@code contract/} PR approved by every consumer. Nor
     * may an unmapped 404 borrow {@code EXAM_NOT_FOUND}: that would assert the endpoint exists and
     * the exam does not. The <i>absence</i> of {@code code} is the honest signal, and the web page
     * reads it exactly that way - a 404 carrying a {@code code} means "no such exam", a 404
     * without one means "not deployed yet". Section 4.1's rule holds on both paths: no stack
     * trace, no SQL, no SOAP envelope and no gRPC internals reach the client.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
        if (e instanceof ErrorResponse spring) {
            HttpStatus status = HttpStatus.resolve(spring.getStatusCode().value());
            if (status != null && status != HttpStatus.INTERNAL_SERVER_ERROR) {
                return springFailure(status, e);
            }
        }
        log.error("unhandled exception", e);
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        detail.setTitle(HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase());
        detail.setDetail("The request could not be completed.");
        return ResponseEntity.internalServerError()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }

    /**
     * Renders a Spring MVC exception at its own status.
     *
     * <p>Logged at {@code warn} with the message but no stack trace: an unmapped URL is a client
     * mistake, and a scan of a hundred of them must not fill the log with traces. The {@code
     * detail} is written here rather than taken from {@code e.getMessage()}, which would echo the
     * requested path back ("No static resource exams/.../events") - closer to a leak than to
     * information.
     */
    private ResponseEntity<ProblemDetail> springFailure(HttpStatus status, Exception e) {
        log.warn("{} {} - {}", status.value(), e.getClass().getSimpleName(), e.getMessage());
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(status.getReasonPhrase());
        problem.setDetail(
                status == HttpStatus.NOT_FOUND
                        ? "No endpoint matches this request."
                        : "The request could not be completed.");
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private ResponseEntity<ProblemDetail> validationFailure(String detail) {
        log.warn("{} - {}", ErrorCode.VALIDATION_FAILED, detail);
        ProblemDetail problem = problem(ErrorCode.VALIDATION_FAILED, truncate(detail));
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static ResponseEntity.BodyBuilder problemResponse(ExamFlowException e) {
        return ResponseEntity.status(e.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private static ProblemDetail problem(ExamFlowException e) {
        return problem(e.code(), e.getMessage());
    }

    /**
     * Builds the body of {@code errors.md} section 3: {@code type}, {@code title}, {@code status},
     * {@code detail} and {@code code}.
     *
     * <p>{@code setProperty} is the right hook rather than a wrapper type: Spring's
     * {@code ProblemDetailJacksonMixin} exposes the properties map through {@code @JsonAnyGetter},
     * so {@code code} serialises as a top-level field exactly as the contract shows it.
     */
    private static ProblemDetail problem(ErrorCode code, String detail) {
        HttpStatus status = HttpStatus.valueOf(code.httpStatus());
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(status.getReasonPhrase());
        problem.setDetail(detail);
        problem.setProperty("code", code.name());
        return problem;
    }

    /**
     * Summarises field errors as "field: message".
     *
     * <p>It never calls {@code getRejectedValue()}. A violation on {@code acceptedAnswers} would
     * otherwise copy the correct answers into a 400 body - defeating the whole write-only design
     * from the opposite direction.
     */
    private static String describe(MethodArgumentNotValidException e) {
        String fields = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("; "));
        if (!fields.isEmpty()) {
            return fields;
        }
        // A class-level constraint such as @ExamWindowValid that did not name a field.
        String global = e.getBindingResult().getGlobalErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .distinct()
                .collect(Collectors.joining("; "));
        return global.isEmpty() ? "the request is invalid" : global;
    }

    private static String describe(ConstraintViolation<?> violation) {
        return violation.getPropertyPath() + ": " + violation.getMessage();
    }

    private static String truncate(String detail) {
        if (detail == null) {
            return "the request is invalid";
        }
        return detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL);
    }
}
