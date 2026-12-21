package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CriterionRepository extends JpaRepository<Criterion, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
