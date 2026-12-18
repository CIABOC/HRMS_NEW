package lk.gov.ciaboc.hrms.cadre;

import jakarta.persistence.Entity;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class CadreVersion extends EffectiveDated {
    private Long cadreLineId;
    private int approvedCount;
    private int previousCount;
    private String sourceNo;
    private String approvingAuthority;
    private String referenceNo;
    private String exceptionReason;
}
