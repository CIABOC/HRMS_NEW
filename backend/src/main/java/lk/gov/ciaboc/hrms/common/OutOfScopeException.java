package lk.gov.ciaboc.hrms.common;

import org.springframework.security.access.AccessDeniedException;

/** The user holds the permission, but not for the organizational unit concerned. */
public class OutOfScopeException extends AccessDeniedException {
    public OutOfScopeException(String message) {
        super(message);
    }
}
