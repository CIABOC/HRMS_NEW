package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DesignationCategoryRepository extends JpaRepository<DesignationCategory, Long> {

    @Query("select v from DesignationCategory v where v.effectiveTo is null or (v.effectiveTo > :date and v.effectiveTo > v.effectiveFrom)")
    List<DesignationCategory> findReaching(LocalDate date);

    Optional<DesignationCategory> findByDesignationIdAndEffectiveToIsNull(Long designationId);

    List<DesignationCategory> findByDesignationIdOrderByIdDesc(Long designationId);
}
