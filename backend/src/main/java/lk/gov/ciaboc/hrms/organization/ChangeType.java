package lk.gov.ciaboc.hrms.organization;

public enum ChangeType {
    CREATE_UNIT, UPDATE_UNIT, MOVE_UNIT, CLOSE_UNIT,
    MOVE_POST, SET_REPORTING,
    CATEGORIZE_DESIGNATION, MOVE_CATEGORY;

    public enum Kind { UNIT, POST, DESIGNATION, CATEGORY }

    public Kind kind() {
        return switch (this) {
            case CREATE_UNIT, UPDATE_UNIT, MOVE_UNIT, CLOSE_UNIT -> Kind.UNIT;
            case MOVE_POST, SET_REPORTING -> Kind.POST;
            case CATEGORIZE_DESIGNATION -> Kind.DESIGNATION;
            case MOVE_CATEGORY -> Kind.CATEGORY;
        };
    }
}
