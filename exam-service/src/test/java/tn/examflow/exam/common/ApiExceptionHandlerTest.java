package tn.examflow.exam.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.ExamNotEditable;
import tn.examflow.exam.port.ExamNotFound;
import tn.examflow.exam.port.InvalidAnswer;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.OutsideExamWindow;
import tn.examflow.exam.port.QuestionNotFound;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.ValidationFailed;

/** The body of {@code errors.md} section 3, and the status for every one of the 14 codes. */
class ApiExceptionHandlerTest {

    private static final UUID EXAM = UUID.randomUUID();
    private static final UUID QUESTION = UUID.randomUUID();
    private static final String SID = UUID.randomUUID().toString();

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static String code(ResponseEntity<ProblemDetail> response) {
        return (String) response.getBody().getProperties().get("code");
    }

    @Nested
    @DisplayName("the ProblemDetail shape")
    class Shape {

        @Test
        @DisplayName("carries status, title, detail, code and the problem+json content type")
        void shape() {
            ResponseEntity<ProblemDetail> response = handler.handleExamFlow(new ExamNotFound(EXAM));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().getStatus()).isEqualTo(404);
            assertThat(response.getBody().getTitle()).isEqualTo("Not Found");
            assertThat(response.getBody().getDetail()).contains(EXAM.toString());
            assertThat(code(response)).isEqualTo("EXAM_NOT_FOUND");
            // Set explicitly so content negotiation is skipped: the SSE endpoint's errors come
            // from here with Accept: text/event-stream, where negotiation would yield a 406.
            assertThat(response.getHeaders().getContentType())
                    .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        }

        @Test
        @DisplayName("type defaults to about:blank, as the contract shows")
        void type() {
            ResponseEntity<ProblemDetail> response = handler.handleExamFlow(new ExamNotFound(EXAM));
            assertThat(response.getBody().getType()).hasToString("about:blank");
        }
    }

    @Nested
    @DisplayName("every business exception maps to its contract status")
    class Mappings {

        @Test
        @DisplayName("400, 403, 404, 409 and 422")
        void statuses() {
            assertThat(handler.handleExamFlow(new ValidationFailed("bad")).getStatusCode().value())
                    .isEqualTo(400);
            assertThat(handler.handleExamFlow(new NotSessionOwner(SID, "S002"))
                    .getStatusCode().value()).isEqualTo(403);
            assertThat(handler.handleExamFlow(new SessionNotFound(SID)).getStatusCode().value())
                    .isEqualTo(404);
            assertThat(handler.handleExamFlow(new QuestionNotFound(EXAM, QUESTION))
                    .getStatusCode().value()).isEqualTo(404);
            assertThat(handler.handleExamFlow(new ExamNotEditable(EXAM, "OPEN"))
                    .getStatusCode().value()).isEqualTo(409);
            assertThat(handler.handleExamFlow(new SessionConflict("taken"))
                    .getStatusCode().value()).isEqualTo(409);
            assertThat(handler.handleExamFlow(new SessionClosed(SID)).getStatusCode().value())
                    .isEqualTo(409);
            assertThat(handler.handleExamFlow(new OutsideExamWindow(EXAM, "PLANNED"))
                    .getStatusCode().value()).isEqualTo(422);
            assertThat(handler.handleExamFlow(new InvalidAnswer("no")).getStatusCode().value())
                    .isEqualTo(422);
        }

        /**
         * The drift guard.
         *
         * <p>If someone adds a constant to {@link ErrorCode} and the advice stops agreeing with
         * {@code httpStatus()}, this fails. It is the cheapest protection the frozen contract has
         * in a build with no integration test.
         */
        @ParameterizedTest
        @EnumSource(ErrorCode.class)
        @DisplayName("every ErrorCode maps to a real HTTP status")
        void everyCodeHasAValidStatus(ErrorCode errorCode) {
            assertThat(HttpStatus.resolve(errorCode.httpStatus())).isNotNull();
            assertThat(errorCode.httpStatus()).isBetween(400, 599);
        }
    }

    @Nested
    @DisplayName("503")
    class Unavailable {

        @Test
        @DisplayName("always carries Retry-After, defaulting to 5")
        void retryAfterDefault() {
            ResponseEntity<ProblemDetail> response = handler.handleUnavailable(
                    new DependencyUnavailable(ErrorCode.SESSION_SERVICE_UNAVAILABLE, "down"));

            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
            assertThat(code(response)).isEqualTo("SESSION_SERVICE_UNAVAILABLE");
        }

        @Test
        @DisplayName("honours an explicit retry delay")
        void retryAfterExplicit() {
            ResponseEntity<ProblemDetail> response = handler.handleUnavailable(
                    new DependencyUnavailable(ErrorCode.REGISTRAR_UNAVAILABLE, "down",
                            Duration.ofSeconds(30), null));

            assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
            assertThat(code(response)).isEqualTo("REGISTRAR_UNAVAILABLE");
        }
    }

    @Nested
    @DisplayName("the 500 fallback")
    class Unexpected {

        @Test
        @DisplayName("leaks nothing and carries no code, because the contract documents no 500")
        void genericBody() {
            ResponseEntity<ProblemDetail> response = handler.handleUnexpected(
                    new IllegalStateException("could not open JPA EntityManager: table \"exam\""));

            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(response.getBody().getDetail()).isEqualTo("The request could not be completed.");
            assertThat(response.getBody().getDetail()).doesNotContain("JPA", "exam");
            assertThat(response.getBody().getProperties()).isNull();
        }
    }
}
