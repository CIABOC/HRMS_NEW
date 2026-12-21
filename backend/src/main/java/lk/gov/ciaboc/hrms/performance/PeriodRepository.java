package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PeriodRepository extends JpaRepository<Period, Long> {
    boolean existsByCodeIgnoreCase(String code);

    java.util.List<Period> findAllByOrderByStartDateDesc();
}
