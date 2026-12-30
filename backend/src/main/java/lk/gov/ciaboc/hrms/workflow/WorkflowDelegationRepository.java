package lk.gov.ciaboc.hrms.workflow;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WorkflowDelegationRepository extends JpaRepository<WorkflowDelegation, Long> {
    @Query("select d from WorkflowDelegation d where lower(d.delegate) = lower(?1) and d.revokedAt is null")
    List<WorkflowDelegation> activeForDelegate(String delegate);

    @Query("select d from WorkflowDelegation d where lower(d.delegator) = lower(?1) and d.revokedAt is null")
    List<WorkflowDelegation> activeForDelegator(String delegator);

    @Query("select d from WorkflowDelegation d where lower(d.delegator) = lower(?1) or lower(d.delegate) = lower(?1) order by d.validFrom desc, d.id desc")
    List<WorkflowDelegation> involving(String username);

    List<WorkflowDelegation> findAllByOrderByValidFromDescIdDesc();
}
