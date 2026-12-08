package tn.examflow.exam.integration.registrar;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tn.examflow.exam.integration.registrar.generated.FaultCodeType;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.EligibilityDenied;
import tn.examflow.exam.port.EligibilityPort;
import tn.examflow.exam.port.ErrorCode;

/**
 * Real SOAP implementation of {@link EligibilityPort} (plan section 8 item 6).
 *
 * <p>Active whenever the {@code fake} profile is not active. Every definite answer from the
 * registrar refreshes {@code eligibility_snapshot}. When the registrar is unreachable, the cached
 * answer is consulted ONLY if younger than {@code registrar.eligibility-cache-ttl} (24 h by default,
 * decision 10).
 */
@Component
@Profile("!fake-registrar")
public class RegistrarEligibilityAdapter implements EligibilityPort {

    private static final Logger log = LoggerFactory.getLogger(RegistrarEligibilityAdapter.class);

    private final RegistrarClient registrarClient;
    private final EligibilityCacheStore cacheStore;
    private final RegistrarProperties properties;
    private final Clock clock;

    public RegistrarEligibilityAdapter(RegistrarClient registrarClient,
                                     EligibilityCacheStore cacheStore,
                                     RegistrarProperties properties,
                                     Clock clock) {
        this.registrarClient = registrarClient;
        this.cacheStore = cacheStore;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Decision check(String studentId, String courseCode) {
        try {
            Instant checkedAt = registrarClient.checkEligibility(studentId, courseCode);
            cacheStore.saveAllowed(studentId, courseCode, checkedAt);
            return Decision.live(checkedAt);
        } catch (RegistrarBusinessFaultException fault) {
            ErrorCode errorCode = toEligibilityErrorCode(fault.getFaultCode());
            cacheStore.saveDenied(studentId, courseCode, errorCode, clock.instant());
            throw new EligibilityDenied(errorCode, fault.getMessage());
        } catch (RegistrarUnavailableException unavailable) {
            return fallbackToCache(studentId, courseCode, unavailable);
        }
    }

    private Decision fallbackToCache(String studentId, String courseCode,
                                     RegistrarUnavailableException cause) {
        Instant now = clock.instant();
        Duration ttl = properties.getEligibilityCacheTtl();

        Optional<EligibilitySnapshot> cached = cacheStore.find(studentId, courseCode)
                .filter(snapshot -> isFresh(snapshot.getCheckedAt(), now, ttl));

        if (cached.isEmpty()) {
            throw new DependencyUnavailable(
                    ErrorCode.REGISTRAR_UNAVAILABLE,
                    "Registrar is unreachable and no fresh eligibility snapshot exists for " + studentId,
                    cause);
        }

        EligibilitySnapshot snapshot = cached.get();
        if (snapshot.isEligible()) {
            log.warn("Registrar unreachable; using cached ALLOWED decision for ({}, {}) from {}",
                    studentId, courseCode, snapshot.getCheckedAt());
            return Decision.cached(snapshot.getCheckedAt());
        }

        log.warn("Registrar unreachable; using cached DENIED ({}) decision for ({}, {}) from {}",
                snapshot.getFaultCode(), studentId, courseCode, snapshot.getCheckedAt());
        throw new EligibilityDenied(
                snapshot.getFaultCode(),
                "Cached registrar denial (" + snapshot.getFaultCode() + ") for " + studentId);
    }

    private static boolean isFresh(Instant checkedAt, Instant now, Duration ttl) {
        return checkedAt != null && checkedAt.plus(ttl).isAfter(now);
    }

    private static ErrorCode toEligibilityErrorCode(FaultCodeType faultCode) {
        if (faultCode == FaultCodeType.STUDENT_NOT_ENROLLED) {
            return ErrorCode.STUDENT_NOT_ENROLLED;
        }
        if (faultCode == FaultCodeType.FEES_UNPAID) {
            return ErrorCode.FEES_UNPAID;
        }
        // EXAM_PERIOD_CLOSED and GRADE_ALREADY_PUBLISHED belong to PublishGrade and cannot
        // reach CheckEligibility - but an IllegalStateException here would surface as a 500
        // with no `code` property, and contracts/errors.md makes `code` mandatory on every
        // error body. 503 REGISTRAR_UNAVAILABLE is the honest answer: the registrar said
        // something this client cannot act on.
        throw new DependencyUnavailable(ErrorCode.REGISTRAR_UNAVAILABLE,
                "unexpected fault code for CheckEligibility: " + faultCode, null);
    }
}
