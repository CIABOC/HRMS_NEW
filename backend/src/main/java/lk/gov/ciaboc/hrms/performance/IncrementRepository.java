package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IncrementRepository extends JpaRepository<Increment, Long> {
    java.util.Optional<Increment> findByAppraisalId(Long appraisalId);
}
