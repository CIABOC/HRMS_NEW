package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.*;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class OrgUnitVersion extends EffectiveDated {
    private Long unitId;
    private String nameEn;
    private String nameSi;
    private String nameTa;
    private Long typeId;
    private Long parentId;
    private Long locationId;
    private Long costCentreId;
    @Enumerated(EnumType.STRING)
    private UnitStatus status;
    private Long changeSetId;
}
