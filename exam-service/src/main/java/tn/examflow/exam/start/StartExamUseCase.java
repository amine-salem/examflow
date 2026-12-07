package tn.examflow.exam.start;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tn.examflow.exam.exam.Exam;
import tn.examflow.exam.exam.ExamRepository;
import tn.examflow.exam.exam.ExamStatus;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ExamNotFound;
import tn.examflow.exam.port.OutsideExamWindow;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;
import tn.examflow.exam.submission.Submission;
import tn.examflow.exam.submission.SubmissionRepository;
import tn.examflow.exam.submission.SubmissionStatus;

/**
 * Starting an exam: the eight steps of plan section 7 item 7 and diagram 11.1.
 *
 * <pre>
 *   1. load the exam                                     404 EXAM_NOT_FOUND
 *   2. check the window                                  422 OUTSIDE_EXAM_WINDOW
 *   3. look for an existing submission    STARTING -> reuse its id
 *                                         anything else -> 409 SESSION_ALREADY_EXISTS
 *   4. eligibilityPort.check(...)                        403 or 503        (SOAP)
 *   5. save the submission as STARTING with a new UUID
 *   6. sessionPort.open(sid, examId, studentId, durationSeconds, closesAt)  (gRPC)
 *   7. set IN_PROGRESS and store endsAt
 *   8. the controller returns 201 + Location
 * </pre>
 *
 * <p><b>There is deliberately no {@code @Transactional} on this class.</b> Steps 4 and 6 are
 * remote calls - SOAP to the registrar, gRPC to session-service - and a transaction spanning them
 * would pin a database connection for the length of their deadlines, turning a slow dependency
 * into exhausted connections. So the two writes (5 and 7) are separate single-statement
 * transactions with the remote call in between.
 *
 * <p><b>That split is the whole reason {@code STARTING} exists.</b> If step 6 fails - 503, a
 * deadline, a crash - the row stays {@code STARTING} and nothing is lost: the student retries,
 * step 3 finds it and reuses <i>the same</i> session id. That is exactly what the OpenAPI
 * description promises: "a submission still in {@code STARTING} is resumed and returns the same
 * session id, never a duplicate". Had both writes sat in one transaction around the gRPC call,
 * a failure would roll the row back and the next attempt would mint a second id.
 *
 * <p><b>exam-service never computes {@code endsAt}.</b> Decision 4 puts
 * {@code min(start + duration, closesAt)} in session-service, so step 7 stores what step 6
 * returned. This service passes the ingredients ({@code durationSeconds}, {@code closesAt}) and
 * takes the answer.
 */
@Service
public class StartExamUseCase {

    private static final Logger log = LoggerFactory.getLogger(StartExamUseCase.class);

    private final ExamRepository exams;
    private final SubmissionRepository submissions;
    private final EligibilityPort eligibility;
    private final SessionPort sessionPort;
    private final Clock clock;

    public StartExamUseCase(ExamRepository exams, SubmissionRepository submissions,
                            EligibilityPort eligibility, SessionPort sessionPort, Clock clock) {
        this.exams = exams;
        this.submissions = submissions;
        this.eligibility = eligibility;
        this.sessionPort = sessionPort;
        this.clock = clock;
    }

    public StartExamResponse start(UUID examId, String studentId) {

        // 1. The exam. Loaded without its questions: this flow needs only the course code, the
        //    window and the duration, and dragging the whole paper in would be wasted work.
        Exam exam = exams.findById(examId).orElseThrow(() -> new ExamNotFound(examId));

        // 2. The window. 422, not 409: the request is internally consistent and the client could
        //    not have known - it conflicts with reality, which is errors.md section 2's rule.
        ExamStatus status = exam.statusAt(Instant.now(clock));
        if (status != ExamStatus.OPEN) {
            throw new OutsideExamWindow(examId, status.name());
        }

        // 3. One attempt per student per exam (decision 5), enforced for real by
        //    uq_submission_exam_student; this read turns the race into a clean 409 in the
        //    ordinary case.
        UUID sessionId = resolveSessionId(examId, studentId);

        // 4. Eligibility. Returning at all means allowed - a refusal is an exception, so this
        //    cannot be forgotten. Re-checked on a resume too: fees may have gone unpaid since.
        EligibilityPort.Decision decision = eligibility.check(studentId, exam.getCourseCode());

        // 5. Park the attempt before going near session-service.
        saveStarting(sessionId, exam, studentId, decision);

        // 6. Open the session. May throw SessionConflict (409), SessionClosed (409) or
        //    DependencyUnavailable (503); in every case the STARTING row survives for a retry.
        SessionPort.SessionInfo session = sessionPort.open(sessionId.toString(),
                examId.toString(), studentId, exam.durationSeconds(), exam.getClosesAt());

        // 7. Promote, storing session-service's own startedAt and endsAt.
        markInProgress(sessionId, session);

        return new StartExamResponse(sessionId, session.endsAt(), session.serverTime());
    }

    /**
     * Step 3: the session id to use - the existing one when resuming, otherwise a fresh UUID.
     *
     * <p>exam-service chooses the id rather than session-service, because the submission and the
     * session are the same identity (decision 2) and this service owns the submission.
     */
    private UUID resolveSessionId(UUID examId, String studentId) {
        return submissions.findByExamIdAndStudentId(examId, studentId)
                .map(existing -> {
                    if (existing.getStatus() == SubmissionStatus.STARTING) {
                        log.info("resuming STARTING submission {} for student {} on exam {}",
                                existing.getId(), studentId, examId);
                        return existing.getId();
                    }
                    throw new SessionConflict("student " + studentId + " already has session "
                            + existing.getId() + " for exam " + examId + ", in status "
                            + existing.getStatus());
                })
                .orElseGet(UUID::randomUUID);
    }

    /**
     * Step 5. A single {@code save}, so it is its own transaction with no remote call inside it.
     *
     * <p>On a resume the row is already there and is left exactly as it was, including its
     * original {@code eligibilitySource}: that field records how the <i>attempt</i> was
     * authorised, and rewriting it would lose the fact that the first check came from the cache.
     */
    private void saveStarting(UUID sessionId, Exam exam, String studentId,
                              EligibilityPort.Decision decision) {
        if (submissions.existsById(sessionId)) {
            return;
        }
        submissions.save(new Submission(sessionId, exam, studentId, decision.source()));
    }

    /**
     * Step 7.
     *
     * <p>Loaded with its exam so the association is initialised rather than a proxy that would
     * be detached the moment this read's transaction ends.
     */
    private void markInProgress(UUID sessionId, SessionPort.SessionInfo session) {
        Submission submission = submissions.findWithExamById(sessionId)
                .orElseThrow(() -> new SessionNotFound(sessionId.toString()));
        submission.markInProgress(session.startedAt(), session.endsAt());
        submissions.save(submission);
    }
}
