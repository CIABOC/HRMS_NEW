package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionAssessmentRepository extends JpaRepository<PromotionAssessment, Long> {
    java.util.List<PromotionAssessment> findByEmployeeIdOrderByIdDesc(Long employeeId);
}
