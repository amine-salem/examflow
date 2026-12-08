package tn.examflow.exam.port;

import java.time.Instant;

/**
 * Asks the registrar whether a student may sit an exam.
 *
 * <p><b>Implemented by Talel</b> over SOAP, in {@code integration/registrar/}.
 * <b>Used by Amine</b> in {@code StartExamUseCase}. Until the real adapter is merged, the
 * business code runs against {@code port.fake.FakeEligibilityPort} under the
 * {@code fake-registrar} Spring profile (or {@code fake}, which includes it).
 *
 * <p>Returning normally means "allowed". There is no boolean: a refusal is an exception, so a
 * caller cannot forget to check it.
 */
public interface EligibilityPort {

    /**
     * @param studentId  the student, for example {@code S001}
     * @param courseCode the course of the exam, for example {@code SOA101}
     * @return how the answer was obtained; returning at all means allowed
     * @throws EligibilityDenied       the registrar said no: STUDENT_NOT_ENROLLED or FEES_UNPAID
     * @throws DependencyUnavailable   unreachable, and no usable cached answer (decision 10)
     */
    Decision check(String studentId, String courseCode);

    /** Where a positive answer came from. Stored on the submission as {@code eligibilitySource}. */
    enum Source {
        /** The registrar answered just now. */
        LIVE,
        /** The registrar was unreachable; a positive answer under 24 h old was used (decision 10). */
        CACHE
    }

    /**
     * A positive eligibility answer.
     *
     * @param source    LIVE or CACHE
     * @param checkedAt when the registrar actually answered (not when the cache was read)
     */
    record Decision(Source source, Instant checkedAt) {

        public static Decision live(Instant checkedAt) {
            return new Decision(Source.LIVE, checkedAt);
        }

        public static Decision cached(Instant checkedAt) {
            return new Decision(Source.CACHE, checkedAt);
        }
    }
}
