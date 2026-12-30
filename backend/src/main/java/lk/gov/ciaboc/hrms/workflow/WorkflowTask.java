package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** The decision one step of a stage waits for. */
@Entity
@Getter
@Setter
public class WorkflowTask {
    public enum Status { PENDING, APPROVED, REJECTED, RETURNED, FORWARDED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long instanceId;
    private Long stepId;
    private int stageNo;
    /** Set when the task was forwarded to a named person: then only they can decide it. */
    private String assignedUser;
    private Long forwardedFrom;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PENDING;
    private String decidedBy;
    /** The approver whose authority a delegate used. */
    private String actingFor;
    private Instant decidedAt;
    private String remarks;
    private Instant createdAt = Instant.now();
}
