package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.Setter;

/** One employee's appraisal for one period. */
@Entity
@Table(name = "perf_appraisal")
@Getter
@Setter
public class Appraisal {
    public enum Status { PLANNING, IN_PROGRESS, SUPERVISOR_REVIEW, REVIEW, APPROVED, APPEALED, FINAL }

    public enum AppealOutcome { UPHELD, REVISED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long periodId;
    private Long employeeId;
    private Long policyVersionId;
    private String supervisor;
    private String reviewer;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PLANNING;
    private boolean employeeAgreed;
    private boolean supervisorAgreed;
    private String employeeComment;
    private String supervisorComment;
    private String reviewerComment;
    private String appealReason;
    @Enumerated(EnumType.STRING)
    private AppealOutcome appealOutcome;
    private String appealDecision;
    private String appealDecidedBy;
    private Instant acknowledgedAt;
    private String approvedBy;
    private Instant approvedAt;
    @JdbcTypeCode(SqlTypes.JSON)
    private Scoring.Result result;
    private Double nepi;
    private String category;
    private String createdBy;
    private Instant createdAt = Instant.now();
    @Version
    private int version;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "appraisal_id", nullable = false)
    @OrderBy("sortOrder, id")
    private List<Line> lines = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "appraisal_id", nullable = false)
    @OrderBy("component, id")
    private List<Rating> ratings = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "appraisal_id", nullable = false)
    @OrderBy("eventDate, id")
    private List<Demerit> demerits = new ArrayList<>();
}
