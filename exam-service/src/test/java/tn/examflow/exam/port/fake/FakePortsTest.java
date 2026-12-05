package tn.examflow.exam.port.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.port.EligibilityDenied;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;

/**
 * The fakes are what the whole team codes against until Day 3, so they are worth testing.
 * Time is frozen with a fixed {@link Clock}, which is exactly why plan section 6.9 forbids
 * calling {@code Instant.now()} directly.
 */
class FakePortsTest {

    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Clock FIXED = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final String EXAM = "exam-1";
    private static final String SID = "session-1";

    @Nested
    @DisplayName("FakeEligibilityPort")
    class Eligibility {

        private final FakeEligibilityPort port = new FakeEligibilityPort(FIXED);

        @Test
        void allows_a_normal_student() {
            EligibilityPort.Decision decision = port.check("S001", "SOA101");

            assertThat(decision.source()).isEqualTo(EligibilityPort.Source.LIVE);
            assertThat(decision.checkedAt()).isEqualTo(NOW);
        }

        @Test
        void refuses_S002_with_FEES_UNPAID() {
            assertThatThrownBy(() -> port.check("S002", "SOA101"))
                    .isInstanceOf(EligibilityDenied.class)
                    .extracting(e -> ((EligibilityDenied) e).code())
                    .isEqualTo(ErrorCode.FEES_UNPAID);
        }

        @Test
        void refuses_S003_with_STUDENT_NOT_ENROLLED() {
            assertThatThrownBy(() -> port.check("S003", "SOA101"))
                    .isInstanceOf(EligibilityDenied.class)
                    .extracting(e -> ((EligibilityDenied) e).code())
                    .isEqualTo(ErrorCode.STUDENT_NOT_ENROLLED);
        }

        @Test
        void a_denial_is_a_403() {
            assertThat(ErrorCode.FEES_UNPAID.httpStatus()).isEqualTo(403);
            assertThat(ErrorCode.STUDENT_NOT_ENROLLED.httpStatus()).isEqualTo(403);
        }
    }

    @Nested
    @DisplayName("FakeSessionPort")
    class Sessions {

        private FakeSessionPort port;

        @BeforeEach
        void setUp() {
            port = new FakeSessionPort(FIXED);
        }

        @Test
        void endsAt_is_start_plus_duration() {
            SessionPort.SessionInfo info =
                    port.open(SID, EXAM, "S001", 5400, NOW.plus(Duration.ofHours(3)));

            assertThat(info.endsAt()).isEqualTo(NOW.plus(Duration.ofMinutes(90)));
            assertThat(info.remainingMs()).isEqualTo(Duration.ofMinutes(90).toMillis());
            assertThat(info.status()).isEqualTo(SessionPort.Status.OPEN);
        }

        @Test
        void endsAt_is_capped_by_the_exam_window() {
            Instant windowEnd = NOW.plus(Duration.ofMinutes(20));

            SessionPort.SessionInfo info = port.open(SID, EXAM, "S001", 5400, windowEnd);

            assertThat(info.endsAt()).isEqualTo(windowEnd);
        }

        @Test
        void opening_the_same_id_twice_returns_the_same_session() {
            SessionPort.SessionInfo first =
                    port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));
            SessionPort.SessionInfo second =
                    port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));

            assertThat(second).isEqualTo(first);
        }

        @Test
        void a_second_id_for_the_same_student_and_exam_conflicts() {
            port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));

            assertThatThrownBy(
                    () -> port.open("other", EXAM, "S001", 600, NOW.plus(Duration.ofHours(3))))
                    .isInstanceOf(SessionConflict.class);
        }

        @Test
        void an_end_time_already_passed_is_refused() {
            assertThatThrownBy(
                    () -> port.open(SID, EXAM, "S001", 600, NOW.minus(Duration.ofMinutes(1))))
                    .isInstanceOf(SessionClosed.class);
        }

        @Test
        void closing_twice_is_not_an_error() {
            port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));

            SessionPort.SessionInfo first = port.close(SID);
            SessionPort.SessionInfo second = port.close(SID);

            assertThat(first.status()).isEqualTo(SessionPort.Status.CLOSED);
            assertThat(second.status()).isEqualTo(SessionPort.Status.CLOSED);
            assertThat(second.remainingMs()).isZero();
        }

        @Test
        void an_unknown_session_is_a_404() {
            assertThatThrownBy(() -> port.getState("nope")).isInstanceOf(SessionNotFound.class);
            assertThat(ErrorCode.SESSION_NOT_FOUND.httpStatus()).isEqualTo(404);
        }

        @Test
        void activity_from_another_student_is_refused() {
            port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));
            List<SessionPort.ActivityEvent> events =
                    List.of(new SessionPort.ActivityEvent(SessionPort.ActivityType.HEARTBEAT, NOW));

            assertThatThrownBy(() -> port.sendActivity(SID, "S999", events))
                    .isInstanceOf(tn.examflow.exam.port.NotSessionOwner.class);
        }

        @Test
        void a_cancelled_subscription_completes_the_listener() {
            port.open(SID, EXAM, "S001", 600, NOW.plus(Duration.ofHours(3)));
            boolean[] completed = {false};

            SessionPort.Subscription subscription = port.watchSession(SID, listener(completed));
            subscription.close();

            assertThat(completed[0]).isTrue();
        }

        private SessionPort.Listener listener(boolean[] completed) {
            return new SessionPort.Listener() {
                @Override
                public void onEvent(tn.examflow.exam.port.SessionEvent event) { }

                @Override
                public void onError(Throwable error) { }

                @Override
                public void onCompleted() {
                    completed[0] = true;
                }
            };
        }
    }
}
