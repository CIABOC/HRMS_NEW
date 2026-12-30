package lk.gov.ciaboc.hrms.workflow;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WorkflowVersionRepository extends JpaRepository<WorkflowVersion, Long> {
    List<WorkflowVersion> findByProcessCodeOrderByVersionNoDesc(String processCode);

    Optional<WorkflowVersion> findByProcessCodeAndStatus(String processCode, WorkflowVersion.Status status);

    /** The published version in force on the date: the latest effective date on or before it, then the highest number. */
    @Query("""
            select v from WorkflowVersion v where v.processCode = ?1 and v.status = 'PUBLISHED' and v.effectiveFrom <= ?2
            order by v.effectiveFrom desc, v.versionNo desc limit 1""")
    Optional<WorkflowVersion> inForce(String processCode, LocalDate date);

    @Query("select coalesce(max(v.versionNo), 0) from WorkflowVersion v where v.processCode = ?1")
    int lastNumber(String processCode);
}
