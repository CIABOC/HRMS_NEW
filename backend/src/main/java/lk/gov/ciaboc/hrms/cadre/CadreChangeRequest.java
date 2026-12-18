package lk.gov.ciaboc.hrms.cadre;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class CadreChangeRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String requestNo;
    private Long designationId;
    private Long gradeId;
    private Long unitId;
    private int oldCount;
    private int newCount;
    private LocalDate effectiveDate;
    private String approvingAuthority;
    private String referenceNo;
    private String reason;
    /** What happens to posts that are no longer approved: FROZEN or ABOLISHED. */
    @Enumerated(EnumType.STRING)
    private PostStatus reductionAction = PostStatus.FROZEN;
    private String exceptionReason;
    @Enumerated(EnumType.STRING)
    private RequestStatus status = RequestStatus.DRAFT;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String submittedBy;
    private Instant submittedAt;
    private String decidedBy;
    private Instant decidedAt;
    private String decisionRemarks;
    @Version
    private long rowVersion;

    public CadreLedger.Line line() {
        return new CadreLedger.Line(designationId, gradeId, unitId);
    }
}
