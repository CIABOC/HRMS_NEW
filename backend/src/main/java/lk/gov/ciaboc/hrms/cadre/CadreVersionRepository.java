package lk.gov.ciaboc.hrms.cadre;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CadreVersionRepository extends JpaRepository<CadreVersion, Long> {
    Optional<CadreVersion> findByCadreLineIdAndEffectiveToIsNull(Long cadreLineId);

    @Query("select v from CadreVersion v where v.effectiveFrom <= :date and (v.effectiveTo is null or v.effectiveTo > :date)")
    List<CadreVersion> findInForce(LocalDate date);

    List<CadreVersion> findAllByOrderByEffectiveFromDescIdDesc();
}
