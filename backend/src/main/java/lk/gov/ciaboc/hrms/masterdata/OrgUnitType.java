package lk.gov.ciaboc.hrms.masterdata;

import jakarta.persistence.Entity;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class OrgUnitType extends RefEntity {
    /** Units sit under a type of lower rank, or under their own type if it allows nesting. */
    private int rank;
    private boolean allowsNesting;

    public boolean mayBeUnder(OrgUnitType parent) {
        return parent.rank < rank || (allowsNesting && parent.getId().equals(getId()));
    }
}
