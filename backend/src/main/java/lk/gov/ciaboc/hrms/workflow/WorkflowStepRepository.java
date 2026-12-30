package lk.gov.ciaboc.hrms.workflow;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowStepRepository extends JpaRepository<WorkflowStep, Long> {
    List<WorkflowStep> findByVersionIdOrderByStageNoAscIdAsc(Long versionId);

    void deleteByVersionId(Long versionId);
}
