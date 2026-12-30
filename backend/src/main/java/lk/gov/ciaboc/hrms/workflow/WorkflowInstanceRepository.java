package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, Long> {
    /** Locked, so that two approvers of the same stage cannot both move it on. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from WorkflowInstance i where i.processCode = ?1 and i.subjectId = ?2 and i.status = 'ACTIVE'")
    Optional<WorkflowInstance> activeForUpdate(String processCode, Long subjectId);

    Optional<WorkflowInstance> findByProcessCodeAndSubjectIdAndStatus(String processCode, Long subjectId, WorkflowInstance.Status status);

    List<WorkflowInstance> findByProcessCodeAndSubjectIdOrderByIdDesc(String processCode, Long subjectId);

    List<WorkflowInstance> findByStatusOrderByStartedAtAsc(WorkflowInstance.Status status);
}
