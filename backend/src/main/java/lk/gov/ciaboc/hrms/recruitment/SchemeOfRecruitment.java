package lk.gov.ciaboc.hrms.recruitment;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** The approved rules for filling the posts of a designation (requirement 5.5). Superseded, never deleted. */
@Entity
@Getter
@Setter
@Table(name = "scheme_of_recruitment")
public class SchemeOfRecruitment {

    public enum Status {
        DRAFT, SUBMITTED, RETURNED, REJECTED, APPROVED, SUPERSEDED, WITHDRAWN;

        public boolean editable() {
            return this == DRAFT || this == RETURNED;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String sorNo;
    private String title;
    private Long designationId;
    private Long gradeId;
    private String referenceNo;
    private String approvingBody;
    private LocalDate effectiveFrom;
    private String summary;
    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String submittedBy;
    private Instant submittedAt;
    private String decidedBy;
    private Instant decidedAt;
    private String decisionRemarks;
    private Long supersededBy;
    private Instant supersededAt;
    @Version
    private int version;
}
