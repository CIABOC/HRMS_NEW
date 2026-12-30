package lk.gov.ciaboc.hrms.workflow;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowTaskRepository extends JpaRepository<WorkflowTask, Long> {
    List<WorkflowTask> findByInstanceIdOrderByIdAsc(Long instanceId);

    List<WorkflowTask> findByInstanceIdInAndStatus(Collection<Long> instanceIds, WorkflowTask.Status status);
}
