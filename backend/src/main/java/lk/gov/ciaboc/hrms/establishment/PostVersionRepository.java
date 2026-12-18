package lk.gov.ciaboc.hrms.establishment;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PostVersionRepository extends JpaRepository<PostVersion, Long> {

    @Query("select v from PostVersion v where v.effectiveTo is null or (v.effectiveTo > :date and v.effectiveTo > v.effectiveFrom)")
    List<PostVersion> findReaching(LocalDate date);

    Optional<PostVersion> findByPostIdAndEffectiveToIsNull(Long postId);

    List<PostVersion> findByPostIdOrderByIdDesc(Long postId);

    /** The latest state of every post in one cadre line, in post number order. */
    @Query("""
            select v from PostVersion v join Post p on p.id = v.postId
            where v.effectiveTo is null and v.unitId = :unitId and p.designationId = :designationId and p.gradeId = :gradeId
            order by p.seqNo""")
    List<PostVersion> findLatestInLine(Long designationId, Long gradeId, Long unitId);
}
