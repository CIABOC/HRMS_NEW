package lk.gov.ciaboc.hrms.establishment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PostRepository extends JpaRepository<Post, Long> {
    @Query("select coalesce(max(p.seqNo), 0) from Post p where p.designationId = :designationId")
    int lastSequence(Long designationId);
}
