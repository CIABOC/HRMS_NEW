package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Someone lets another person act on their approvals from validFrom to validTo (both included), for one process or all. */
@Entity
@Getter
@Setter
public class WorkflowDelegation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String delegator;
    private String delegate;
    /** Null: every process. */
    private String processCode;
    private LocalDate validFrom;
    private LocalDate validTo;
    private String reason;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String revokedBy;
    private Instant revokedAt;

    public boolean inForceOn(LocalDate d) {
        return revokedAt == null && !validFrom.isAfter(d) && !validTo.isBefore(d);
    }

    public boolean covers(String process) {
        return processCode == null || processCode.equals(process);
    }
}
