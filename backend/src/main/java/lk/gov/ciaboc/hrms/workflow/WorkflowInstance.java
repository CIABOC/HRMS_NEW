package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One request going through approval. A request returned for correction and submitted again starts a new instance. */
@Entity
@Getter
@Setter
public class WorkflowInstance {
    public enum Status { ACTIVE, APPROVED, REJECTED, RETURNED, WITHDRAWN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String processCode;
    private Long versionId;
    private Long subjectId;
    private String subjectRef;
    private String title;
    /** The unit the request concerns, for approvers limited to units. Null: the whole Commission. */
    private Long unitId;
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> attributes = new HashMap<>();
    @Enumerated(EnumType.STRING)
    private Status status;
    private Integer currentStage;
    private String startedBy;
    private String preparedBy;
    private Instant startedAt = Instant.now();
    private Instant finishedAt;
}
