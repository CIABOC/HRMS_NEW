package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ObjectiveRepository extends JpaRepository<Objective, Long> {
    java.util.List<Objective> findByPeriodIdOrderBySortOrderAscIdAsc(Long periodId);
}
