package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AppraisalRepository extends JpaRepository<Appraisal, Long> {
    java.util.List<Appraisal> findByPeriodId(Long periodId);

    java.util.List<Appraisal> findByEmployeeIdAndStatusOrderByIdAsc(Long employeeId, Appraisal.Status status);

    boolean existsByPeriodIdAndEmployeeId(Long periodId, Long employeeId);
}
