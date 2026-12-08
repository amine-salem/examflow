package tn.examflow.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One fake student: start + answers over REST, then LiveExam until closed.
 */
public final class StudentActor implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(StudentActor.class);

    private final String examId;
    private final String studentId;
    private final StudentActivityPlan plan;
    private final GatewayClient gatewayClient;
    private final LiveExamSession liveExamSession;
    private final AtomicBoolean running;

    public StudentActor(String examId, String studentId, StudentActivityPlan plan,
                        GatewayClient gatewayClient, LiveExamSession liveExamSession,
                        AtomicBoolean running) {
        this.examId = examId;
        this.studentId = studentId;
        this.plan = plan;
        this.gatewayClient = gatewayClient;
        this.liveExamSession = liveExamSession;
        this.running = running;
    }

    @Override
    public void run() {
        try {
            log.info("[{}] starting exam {} (cheater={})", studentId, examId, plan.cheater());
            String sessionId = gatewayClient.startExam(examId, studentId);
            log.info("[{}] session {}", studentId, sessionId);

            try {
                gatewayClient.saveSampleAnswers(examId, sessionId, studentId);
            } catch (Exception e) {
                // Demo still works if answers fail; LiveExam is the point of step 5.
                log.warn("[{}] could not save sample answers: {}", studentId, e.toString());
            }

            liveExamSession.runUntilClosed(sessionId, studentId, plan, running);
            log.info("[{}] finished", studentId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.info("[{}] interrupted", studentId);
        } catch (Exception e) {
            log.error("[{}] failed: {}", studentId, e.toString());
        }
    }
}
