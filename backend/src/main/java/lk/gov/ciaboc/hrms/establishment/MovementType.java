package lk.gov.ciaboc.hrms.establishment;

public enum MovementType {
    APPOINTMENT, TRANSFER, PROMOTION, ACTING, ATTACHMENT, TEMPORARY_COVER;

    public Basis basis() {
        return switch (this) {
            case APPOINTMENT, TRANSFER, PROMOTION -> Basis.PERMANENT;
            case ACTING -> Basis.ACTING;
            case ATTACHMENT, TEMPORARY_COVER -> Basis.TEMPORARY;
        };
    }
}
