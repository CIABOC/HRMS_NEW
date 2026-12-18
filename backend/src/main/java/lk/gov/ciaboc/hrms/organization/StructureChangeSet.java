package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lombok.Getter;
import lombok.Setter;

/** A draft of structure changes. Nothing in it is official until it is approved. */
@Entity
@Getter
@Setter
public class StructureChangeSet {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String changeNo;
    private String title;
    private LocalDate effectiveDate;
    private String reason;
    private String referenceNo;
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
}
