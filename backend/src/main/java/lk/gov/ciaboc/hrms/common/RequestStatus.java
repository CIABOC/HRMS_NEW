package lk.gov.ciaboc.hrms.common;

public enum RequestStatus {
    DRAFT, SUBMITTED, RETURNED, APPROVED, REJECTED, DISCARDED;

    public boolean editable() {
        return this == DRAFT || this == RETURNED;
    }
}
