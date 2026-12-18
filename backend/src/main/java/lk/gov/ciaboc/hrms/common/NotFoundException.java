package lk.gov.ciaboc.hrms.common;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String what, Object id) {
        super(what + " " + id + " was not found.");
    }
}
