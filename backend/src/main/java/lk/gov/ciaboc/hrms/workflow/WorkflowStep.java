package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * One approval in a stage. Stages run in order; the steps of one stage run in parallel and must all approve. A step
 * with a condition is skipped when the request does not meet it.
 */
@Entity
@Getter
@Setter
public class WorkflowStep {
    /** PERMISSION: anyone holding it. ROLE: anyone assigned the role. DESIGNATION: whoever holds or acts in a post of it. USER: one account. */
    public enum ApproverType { PERMISSION, ROLE, DESIGNATION, USER }

    /** SUBJECT_UNIT: only approvers responsible for the request's unit (by role scope, or by holding a post in that unit or above it). */
    public enum UnitRule { ANY, SUBJECT_UNIT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long versionId;
    private int stageNo;
    private String name;
    @Enumerated(EnumType.STRING)
    private ApproverType approverType;
    private String approverValue;
    @Enumerated(EnumType.STRING)
    private UnitRule unitRule = UnitRule.ANY;
    private String conditionAttr;
    private String conditionOp;
    private String conditionValue;
}
