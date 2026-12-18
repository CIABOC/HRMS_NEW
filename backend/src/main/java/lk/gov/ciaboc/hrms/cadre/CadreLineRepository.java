package lk.gov.ciaboc.hrms.cadre;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CadreLineRepository extends JpaRepository<CadreLine, Long> {
    Optional<CadreLine> findByDesignationIdAndGradeIdAndUnitId(Long designationId, Long gradeId, Long unitId);
}
