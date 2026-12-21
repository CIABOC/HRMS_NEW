package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface KpiSetRepository extends JpaRepository<KpiSet, Long> {
    boolean existsByNameIgnoreCase(String name);
}
