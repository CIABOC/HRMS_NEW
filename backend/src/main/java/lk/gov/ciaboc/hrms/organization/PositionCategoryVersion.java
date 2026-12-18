package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.Entity;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

/** Where a category is nested, over time. */
@Entity
@Getter
@Setter
public class PositionCategoryVersion extends EffectiveDated {
    private Long categoryId;
    private Long parentId;
    private Long changeSetId;
}
