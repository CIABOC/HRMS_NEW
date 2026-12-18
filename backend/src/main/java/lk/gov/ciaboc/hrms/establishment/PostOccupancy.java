package lk.gov.ciaboc.hrms.establishment;

import jakarta.persistence.*;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

/** An employee's time in a post: appointment, transfer, promotion, acting, attachment or temporary cover. */
@Entity
@Getter
@Setter
public class PostOccupancy extends EffectiveDated {
    private Long postId;
    private Long employeeId;
    @Enumerated(EnumType.STRING)
    private MovementType movement;
    @Enumerated(EnumType.STRING)
    private Basis basis;
    @Enumerated(EnumType.STRING)
    private EndReason endReason;
    private String authority;
    private String referenceNo;
    private String remarks;
    private String exceptionReason;
}
