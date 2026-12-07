package tn.examflow.exam.integration.registrar;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EligibilitySnapshotRepository
        extends JpaRepository<EligibilitySnapshot, EligibilitySnapshotId> {
}
