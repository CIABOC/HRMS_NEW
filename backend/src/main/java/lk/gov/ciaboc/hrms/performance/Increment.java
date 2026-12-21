package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Increment eligibility SIE = P AND E AND R AND A. P comes from the approved NEPI; the rest is recorded by people. */
@Entity
@Table(name = "perf_increment")
@Getter
@Setter
public class Increment {
    public enum Decision { PENDING, APPROVED, WITHHELD, DEFERRED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long appraisalId;
    private boolean performanceOk;
    private Boolean efficiencyBarOk;
    private Boolean serviceOk;
    private Double currentBasic;
    private Double incrementAmount;
    @Enumerated(EnumType.STRING)
    private Decision decision = Decision.PENDING;
    private String decisionReason;
    private String authorityRef;
    private String preparedBy;
    private Instant preparedAt = Instant.now();
    private String decidedBy;
    private Instant decidedAt;
}
