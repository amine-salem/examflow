package tn.examflow.exam.port.fake;

import java.time.Clock;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tn.examflow.exam.port.EligibilityDenied;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ErrorCode;

/**
 * Stand-in for Talel's SOAP adapter, so the start flow can be built and demonstrated from Day 1.
 *
 * <p>Active under the {@code fake-registrar} Spring profile, which {@code fake} also pulls in
 * (see the {@code spring.profiles.group} entry in {@code application.yml}). It disappears the
 * moment the real adapter is merged - nothing else changes, because both implement the same
 * interface.
 *
 * <p><b>Why its own profile name.</b> It used to share {@code fake} with
 * {@link FakeSessionPort}, which made the two inseparable: {@code fake} swapped out the gRPC
 * adapter as well, and {@code FakeSessionPort}'s streams are deliberately inert, so no
 * {@code tick} ever reached the page. Running without {@code fake} was no better - there is
 * still no SOAP adapter, so the context had no {@code EligibilityPort} bean at all and refused
 * to start. {@code fake-registrar} alone is therefore the only profile that demos the real
 * system: faked eligibility, real sessions over gRPC.
 *
 * <p>Answers follow the seeded test data of plan section 6.9, so switching to the real registrar
 * does not change what the demo does:
 * <ul>
 *   <li>{@code S002} - fees unpaid, so {@link ErrorCode#FEES_UNPAID} (demo step 2)</li>
 *   <li>{@code S003} - not enrolled, so {@link ErrorCode#STUDENT_NOT_ENROLLED}</li>
 *   <li>everyone else - allowed, {@code Source.LIVE}</li>
 * </ul>
 */
@Component
@Profile("fake-registrar")
public class FakeEligibilityPort implements EligibilityPort {

    static final String FEES_UNPAID_STUDENT = "S002";
    static final String NOT_ENROLLED_STUDENT = "S003";

    private final Clock clock;

    public FakeEligibilityPort(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Decision check(String studentId, String courseCode) {
        if (FEES_UNPAID_STUDENT.equalsIgnoreCase(studentId)) {
            throw new EligibilityDenied(ErrorCode.FEES_UNPAID,
                    "Student " + studentId + " has unpaid fees for " + courseCode);
        }
        if (NOT_ENROLLED_STUDENT.equalsIgnoreCase(studentId)) {
            throw new EligibilityDenied(ErrorCode.STUDENT_NOT_ENROLLED,
                    "Student " + studentId + " is not enrolled in " + courseCode);
        }
        return Decision.live(Instant.now(clock));
    }
}
