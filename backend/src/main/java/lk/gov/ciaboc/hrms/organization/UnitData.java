package lk.gov.ciaboc.hrms.organization;

/** The describable part of an organizational unit, as proposed in a change set. */
public record UnitData(String code, String nameEn, String nameSi, String nameTa, Long typeId, Long parentId,
        Long locationId, Long costCentreId) {

    public UnitData withParent(Long newParentId) {
        return new UnitData(code, nameEn, nameSi, nameTa, typeId, newParentId, locationId, costCentreId);
    }

    /** Takes everything from the edit except the code (permanent) and the parent (changed by moving). */
    public UnitData withDetails(UnitData edit) {
        return new UnitData(code, edit.nameEn, edit.nameSi, edit.nameTa, edit.typeId, parentId, edit.locationId, edit.costCentreId);
    }
}
