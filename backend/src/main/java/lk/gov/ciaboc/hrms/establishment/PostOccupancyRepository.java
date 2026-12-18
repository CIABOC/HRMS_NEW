package lk.gov.ciaboc.hrms.establishment;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PostOccupancyRepository extends JpaRepository<PostOccupancy, Long> {

    @Query("select o from PostOccupancy o where o.effectiveFrom <= :date and (o.effectiveTo is null or o.effectiveTo > :date)")
    List<PostOccupancy> findInForce(LocalDate date);

    /** In force on the date or at any time after it, so already recorded future postings count too. */
    @Query("""
            select o from PostOccupancy o where o.postId in :postIds
            and (o.effectiveTo is null or (o.effectiveTo > :date and o.effectiveTo > o.effectiveFrom))""")
    List<PostOccupancy> findReaching(Collection<Long> postIds, LocalDate date);

    @Query("""
            select o from PostOccupancy o where o.employeeId = :employeeId and o.basis = 'PERMANENT'
            and (o.effectiveTo is null or (o.effectiveTo > :date and o.effectiveTo > o.effectiveFrom)) order by o.effectiveFrom""")
    List<PostOccupancy> findPermanentReaching(Long employeeId, LocalDate date);

    List<PostOccupancy> findByPostIdOrderByEffectiveFromDescIdDesc(Long postId);

    List<PostOccupancy> findByEmployeeIdOrderByEffectiveFromDescIdDesc(Long employeeId);
}
