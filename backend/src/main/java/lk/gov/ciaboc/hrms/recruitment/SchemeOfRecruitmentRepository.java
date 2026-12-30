package lk.gov.ciaboc.hrms.recruitment;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SchemeOfRecruitmentRepository extends JpaRepository<SchemeOfRecruitment, Long> {

    List<SchemeOfRecruitment> findAllByOrderByIdDesc();

    List<SchemeOfRecruitment> findByDesignationIdAndStatus(Long designationId, SchemeOfRecruitment.Status status);
}
