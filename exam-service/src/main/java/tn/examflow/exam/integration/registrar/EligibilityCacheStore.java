package tn.examflow.exam.integration.registrar;

import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tn.examflow.exam.port.ErrorCode;

/**
 * Short-lived transactional store for {@link EligibilitySnapshot}, kept separate from
 * {@link RegistrarEligibilityAdapter} so no database transaction stays open across SOAP calls.
 */
@Component
public class EligibilityCacheStore {

    private final EligibilitySnapshotRepository repository;

    public EligibilityCacheStore(EligibilitySnapshotRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void saveAllowed(String studentId, String courseCode, Instant checkedAt) {
        EligibilitySnapshotId id = new EligibilitySnapshotId(studentId, courseCode);
        EligibilitySnapshot snapshot = repository.findById(id)
                .map(existing -> {
                    existing.updateAllowed(checkedAt);
                    return existing;
                })
                .orElseGet(() -> EligibilitySnapshot.allowed(studentId, courseCode, checkedAt));
        repository.save(snapshot);
    }

    @Transactional
    public void saveDenied(String studentId, String courseCode,
                           ErrorCode faultCode, Instant checkedAt) {
        EligibilitySnapshotId id = new EligibilitySnapshotId(studentId, courseCode);
        EligibilitySnapshot snapshot = repository.findById(id)
                .map(existing -> {
                    existing.updateDenied(faultCode, checkedAt);
                    return existing;
                })
                .orElseGet(() -> EligibilitySnapshot.denied(studentId, courseCode, faultCode, checkedAt));
        repository.save(snapshot);
    }

    @Transactional(readOnly = true)
    public Optional<EligibilitySnapshot> find(String studentId, String courseCode) {
        return repository.findById(new EligibilitySnapshotId(studentId, courseCode));
    }
}
