package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface KpiRepository extends JpaRepository<Kpi, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
