package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PositionCategoryVersionRepository extends JpaRepository<PositionCategoryVersion, Long> {

    @Query("select v from PositionCategoryVersion v where v.effectiveTo is null or (v.effectiveTo > :date and v.effectiveTo > v.effectiveFrom)")
    List<PositionCategoryVersion> findReaching(LocalDate date);

    Optional<PositionCategoryVersion> findByCategoryIdAndEffectiveToIsNull(Long categoryId);
}
