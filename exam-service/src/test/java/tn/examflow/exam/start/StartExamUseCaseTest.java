package tn.examflow.exam.start;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.exam.Exam;
import tn.examflow.exam.exam.ExamRepository;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.ExamFlowException;
import tn.examflow.exam.port.SessionPort;
import tn.examflow.exam.port.fake.FakeEligibilityPort;
import tn.examflow.exam.port.fake.FakeSessionPort;
import tn.examflow.exam.submission.Submission;
import tn.examflow.exam.submission.SubmissionRepository;
import tn.examflow.exam.submission.SubmissionStatus;

/**
 * The start flow, exactly the cases plan section 7 names: 404, 422, 409, 403, 503, cached
 * eligibility and resuming {@code STARTING}.
 *
 * <p><b>Real fakes, not mocked ports.</b> {@link FakeSessionPort} and {@link FakeEligibilityPort}
 * apply the real rules - including decision 4's {@code min(start + duration, closesAt)} - so
 * these tests check the flow against behaviour rather than against stubbed return values. The
 * two cases the fakes cannot produce (a cached answer and a dependency being down) get a
 * purpose-built stub, and each says so.
 *
 * <p>The repositories are mocked over a small map, because a {@code JpaRepository} has around
 * twenty inherited methods. No Spring context and no database start here.
 */
@DisplayName("StartExamUseCase")
class StartExamUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final String STUDENT = "S001";
    /** Seeded in FakeEligibilityPort as having unpaid fees (demo step 2). */
    private static final String FEES_UNPAID = "S002";
    /** Seeded in FakeEligibilityPort as not enrolled. */
    private static final String NOT_ENROLLED = "S003";

    private ExamRepository exams;
    private SubmissionRepository submissions;
    private Map<UUID, Submission> stored;

    @BeforeEach
    void setUp() {
        exams = mock(ExamRepository.class);
        submissions = mock(SubmissionRepository.class);
        stored = new HashMap<>();

        // A tiny in-memory store behind the mock, so saves are actually visible to later reads -
        // which is what lets these tests assert on the submission's final state.
        when(submissions.save(any(Submission.class))).thenAnswer(call -> {
            Submission saved = call.getArgument(0);
            stored.put(saved.getId(), saved);
            return saved;
        });
        when(submissions.existsById(any())).thenAnswer(call -> stored.containsKey(call.getArgument(0)));
        when(submissions.findWithExamById(any()))
                .thenAnswer(call -> Optional.ofNullable(stored.get(call.getArgument(0))));
        when(submissions.findByExamIdAndStudentId(any(), anyString())).thenReturn(Optional.empty());
    }

    /** Open at NOW: 08:00 to 12:00, so a 90-minute sitting fits inside the window. */
    private Exam openExam() {
        return exam(Instant.parse("2026-12-07T08:00:00Z"), Instant.parse("2026-12-07T12:00:00Z"), 90);
    }

    private Exam exam(Instant opensAt, Instant closesAt, int durationMinutes) {
        Exam exam = new Exam("Architectures Orientees Services", "SOA401",
                opensAt, closesAt, durationMinutes);
        when(exams.findById(exam.getId())).thenReturn(Optional.of(exam));
        return exam;
    }

    private StartExamUseCase useCase(EligibilityPort eligibility, SessionPort sessions) {
        return new StartExamUseCase(exams, submissions, eligibility, sessions, CLOCK);
    }

    private StartExamUseCase useCase() {
        return useCase(new FakeEligibilityPort(CLOCK), new FakeSessionPort(CLOCK));
    }

    @Nested
    @DisplayName("the happy path")
    class HappyPath {

        @Test
        @DisplayName("returns the session id, and endsAt as session-service computed it")
        void startsTheSession() {
            Exam exam = openExam();

            StartExamResponse response = useCase().start(exam.getId(), STUDENT);

            assertThat(response.sessionId()).isNotNull();
            // 09:00 + 90 min, inside the window, so not clamped.
            assertThat(response.endsAt()).isEqualTo(Instant.parse("2026-12-07T10:30:00Z"));
            assertThat(response.serverTime()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("leaves the submission IN_PROGRESS with endsAt stored")
        void promotesTheSubmission() {
            Exam exam = openExam();

            StartExamResponse response = useCase().start(exam.getId(), STUDENT);

            Submission submission = stored.get(response.sessionId());
            assertThat(submission).isNotNull();
            assertThat(submission.getStatus()).isEqualTo(SubmissionStatus.IN_PROGRESS);
            assertThat(submission.getStartedAt()).isEqualTo(NOW);
            assertThat(submission.getEndsAt()).isEqualTo(response.endsAt());
            assertThat(submission.getStudentId()).isEqualTo(STUDENT);
        }

        @Test
        @DisplayName("records that the registrar answered live")
        void recordsTheEligibilitySource() {
            Exam exam = openExam();

            StartExamResponse response = useCase().start(exam.getId(), STUDENT);

            assertThat(stored.get(response.sessionId()).getEligibilitySource())
                    .isEqualTo(EligibilityPort.Source.LIVE);
        }

        @Test
        @DisplayName("clamps endsAt to closesAt when the sitting would overrun (decision 4)")
        void clampsToTheWindowEnd() {
            // Opens 08:00, closes 09:30, 90-minute duration: 09:00 + 90 min would be 10:30, past
            // the close. The exam ends when the window does.
            Exam exam = exam(Instant.parse("2026-12-07T08:00:00Z"),
                    Instant.parse("2026-12-07T09:30:00Z"), 90);

            StartExamResponse response = useCase().start(exam.getId(), STUDENT);

            assertThat(response.endsAt()).isEqualTo(Instant.parse("2026-12-07T09:30:00Z"));
        }
    }

    @Nested
    @DisplayName("step 1 and 2: the exam and its window")
    class ExamAndWindow {

        @Test
        @DisplayName("404 EXAM_NOT_FOUND for an unknown exam")
        void unknownExam() {
            UUID missing = UUID.randomUUID();
            when(exams.findById(missing)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> useCase().start(missing, STUDENT))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.EXAM_NOT_FOUND);
        }

        @Test
        @DisplayName("422 OUTSIDE_EXAM_WINDOW before the exam opens")
        void beforeTheWindow() {
            Exam exam = exam(Instant.parse("2026-12-07T10:00:00Z"),
                    Instant.parse("2026-12-07T12:00:00Z"), 90);

            assertThatThrownBy(() -> useCase().start(exam.getId(), STUDENT))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.OUTSIDE_EXAM_WINDOW);
        }

        @Test
        @DisplayName("422 OUTSIDE_EXAM_WINDOW once the exam has closed")
        void afterTheWindow() {
            Exam exam = exam(Instant.parse("2026-12-07T06:00:00Z"),
                    Instant.parse("2026-12-07T08:00:00Z"), 90);

            assertThatThrownBy(() -> useCase().start(exam.getId(), STUDENT))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.OUTSIDE_EXAM_WINDOW);
        }

        @Test
        @DisplayName("asks the registrar nothing when the window is closed")
        void doesNotCallTheRegistrarOutsideTheWindow() {
            Exam exam = exam(Instant.parse("2026-12-07T10:00:00Z"),
                    Instant.parse("2026-12-07T12:00:00Z"), 90);
            EligibilityPort eligibility = mock(EligibilityPort.class);

            assertThatThrownBy(() ->
                    useCase(eligibility, new FakeSessionPort(CLOCK)).start(exam.getId(), STUDENT))
                    .isInstanceOf(ExamFlowException.class);

            // A SOAP round trip for a request that cannot succeed is pure waste, and the cheapest
            // checks come first for exactly that reason.
            verifyNoInteractions(eligibility);
        }
    }

    @Nested
    @DisplayName("step 3: one attempt per student per exam")
    class ExistingSubmission {

        @Test
        @DisplayName("409 SESSION_ALREADY_EXISTS when an attempt is already IN_PROGRESS")
        void alreadyInProgress() {
            Exam exam = openExam();
            Submission existing = inProgress(exam);

            assertThatThrownBy(() -> useCase().start(exam.getId(), STUDENT))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.SESSION_ALREADY_EXISTS);

            assertThat(existing.getStatus()).isEqualTo(SubmissionStatus.IN_PROGRESS);
        }

        @Test
        @DisplayName("409 SESSION_ALREADY_EXISTS when the exam was already handed in")
        void alreadySubmitted() {
            Exam exam = openExam();
            Submission existing = inProgress(exam);
            existing.finish(SubmissionStatus.SUBMITTED, NOW.minusSeconds(60));

            assertThatThrownBy(() -> useCase().start(exam.getId(), STUDENT))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.SESSION_ALREADY_EXISTS);
        }

        @Test
        @DisplayName("resuming STARTING returns the same session id and inserts nothing new")
        void resumesStarting() {
            Exam exam = openExam();
            UUID sid = UUID.randomUUID();
            Submission starting = new Submission(sid, exam, STUDENT, EligibilityPort.Source.LIVE);
            stored.put(sid, starting);
            when(submissions.findByExamIdAndStudentId(exam.getId(), STUDENT))
                    .thenReturn(Optional.of(starting));

            StartExamResponse response = useCase().start(exam.getId(), STUDENT);

            // The contract's promise: "a submission still in STARTING is resumed and returns the
            // same session id, never a duplicate."
            assertThat(response.sessionId()).isEqualTo(sid);
            assertThat(stored).hasSize(1);
            assertThat(starting.getStatus()).isEqualTo(SubmissionStatus.IN_PROGRESS);
        }

        private Submission inProgress(Exam exam) {
            UUID sid = UUID.randomUUID();
            Submission submission =
                    new Submission(sid, exam, STUDENT, EligibilityPort.Source.LIVE);
            submission.markInProgress(NOW.minusSeconds(600), NOW.plusSeconds(600));
            stored.put(sid, submission);
            when(submissions.findByExamIdAndStudentId(exam.getId(), STUDENT))
                    .thenReturn(Optional.of(submission));
            return submission;
        }
    }

    @Nested
    @DisplayName("step 4: eligibility")
    class Eligibility {

        @Test
        @DisplayName("403 FEES_UNPAID is passed straight through")
        void feesUnpaid() {
            Exam exam = openExam();

            assertThatThrownBy(() -> useCase().start(exam.getId(), FEES_UNPAID))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.FEES_UNPAID);
        }

        @Test
        @DisplayName("403 STUDENT_NOT_ENROLLED is passed straight through")
        void notEnrolled() {
            Exam exam = openExam();

            assertThatThrownBy(() -> useCase().start(exam.getId(), NOT_ENROLLED))
                    .isInstanceOf(ExamFlowException.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.STUDENT_NOT_ENROLLED);
        }

        @Test
        @DisplayName("a refusal saves no submission at all")
        void refusalLeavesNothingBehind() {
            Exam exam = openExam();

            assertThatThrownBy(() -> useCase().start(exam.getId(), FEES_UNPAID))
                    .isInstanceOf(ExamFlowException.class);

            // Step 5 comes after step 4 precisely so a refused student leaves no row that a
            // later retry would resume.
            assertThat(stored).isEmpty();
            verify(submissions, never()).save(any(Submission.class));
        }

        @Test
        @DisplayName("a cached answer is accepted and recorded as CACHE (decision 10)")
        void cachedAnswerIsAccepted() {
            Exam exam = openExam();
            // The fake only ever answers LIVE, so the cached path needs its own stub. The port is
            // a single-method interface, which makes that a one-liner.
            EligibilityPort cached =
                    (studentId, courseCode) -> EligibilityPort.Decision.cached(NOW.minusSeconds(3600));

            StartExamResponse response =
                    useCase(cached, new FakeSessionPort(CLOCK)).start(exam.getId(), STUDENT);

            // The exam starts: an unreachable registrar with a recent positive answer must not
            // stop a student sitting (decision 10). The source is stored so it is auditable.
            assertThat(stored.get(response.sessionId()).getEligibilitySource())
                    .isEqualTo(EligibilityPort.Source.CACHE);
        }

        @Test
        @DisplayName("503 REGISTRAR_UNAVAILABLE propagates and saves nothing")
        void registrarDown() {
            Exam exam = openExam();
            EligibilityPort down = (studentId, courseCode) -> {
                throw new DependencyUnavailable(ErrorCode.REGISTRAR_UNAVAILABLE, "down");
            };

            assertThatThrownBy(() ->
                    useCase(down, new FakeSessionPort(CLOCK)).start(exam.getId(), STUDENT))
                    .isInstanceOf(DependencyUnavailable.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.REGISTRAR_UNAVAILABLE);

            assertThat(stored).isEmpty();
        }
    }

    @Nested
    @DisplayName("step 6: opening the session")
    class OpeningTheSession {

        @Test
        @DisplayName("503 SESSION_SERVICE_UNAVAILABLE propagates")
        void sessionServiceDown() {
            Exam exam = openExam();

            assertThatThrownBy(() ->
                    useCase(new FakeEligibilityPort(CLOCK), downSessionPort()).start(exam.getId(), STUDENT))
                    .isInstanceOf(DependencyUnavailable.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.SESSION_SERVICE_UNAVAILABLE);
        }

        @Test
        @DisplayName("leaves the submission STARTING so a retry resumes the same id")
        void leavesTheRowResumable() {
            Exam exam = openExam();

            assertThatThrownBy(() ->
                    useCase(new FakeEligibilityPort(CLOCK), downSessionPort()).start(exam.getId(), STUDENT))
                    .isInstanceOf(DependencyUnavailable.class);

            // This is the whole reason the two writes are separate transactions with the gRPC
            // call between them. One transaction around step 6 would roll this row back and the
            // student's retry would mint a second session id, breaking decision 5.
            assertThat(stored).hasSize(1);
            assertThat(stored.values().iterator().next().getStatus())
                    .isEqualTo(SubmissionStatus.STARTING);
        }

        private SessionPort downSessionPort() {
            // The fake always succeeds, so the outage needs a mock. Only open() is reached.
            SessionPort port = mock(SessionPort.class);
            when(port.open(anyString(), anyString(), anyString(), anyLong(), any()))
                    .thenThrow(new DependencyUnavailable(
                            ErrorCode.SESSION_SERVICE_UNAVAILABLE, "session-service is down"));
            return port;
        }
    }
}
