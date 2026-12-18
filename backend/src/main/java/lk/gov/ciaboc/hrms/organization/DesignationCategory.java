package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.Entity;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

/** Which category a designation belongs to, over time. */
@Entity
@Getter
@Setter
public class DesignationCategory extends EffectiveDated {
    private Long designationId;
    private Long categoryId;
    private Long changeSetId;
}
