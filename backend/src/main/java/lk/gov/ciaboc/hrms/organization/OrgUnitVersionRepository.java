package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrgUnitVersionRepository extends JpaRepository<OrgUnitVersion, Long> {

    @Query("select v from OrgUnitVersion v where v.effectiveTo is null or (v.effectiveTo > :date and v.effectiveTo > v.effectiveFrom)")
    List<OrgUnitVersion> findReaching(LocalDate date);

    Optional<OrgUnitVersion> findByUnitIdAndEffectiveToIsNull(Long unitId);

    List<OrgUnitVersion> findByUnitIdOrderByIdDesc(Long unitId);
}
