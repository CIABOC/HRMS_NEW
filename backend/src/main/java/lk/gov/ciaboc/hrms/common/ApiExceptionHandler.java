package lk.gov.ciaboc.hrms.common;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Every error leaves the API as an RFC 9457 problem with an "errors" list of readable messages. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    ProblemDetail business(BusinessException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Business rule", e.getMessages());
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ProblemDetail denied(org.springframework.security.access.AccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden", List.of(e instanceof OutOfScopeException
                ? e.getMessage() : "You do not have permission to do this."));
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Not found", List.of(e.getMessage()));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail stale(OptimisticLockingFailureException e) {
        return problem(HttpStatus.CONFLICT, "Conflict",
                List.of("Someone else changed this record at the same time. Reload and try again."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity(DataIntegrityViolationException e) {
        String detail = String.valueOf(e.getMostSpecificCause().getMessage());
        log.warn("Data integrity violation: {}", detail);
        String message;
        if (detail.contains("ex_post_one_occupant")) {
            message = "The post already has a holder of that kind in this period.";
        } else if (detail.contains("ex_employee_one_permanent_post")) {
            message = "The employee already holds another post permanently in this period.";
        } else if (detail.contains("_code_key") || detail.contains("_no_key") || detail.contains("ux_app_user_username")) {
            message = "That code, number or username is already in use.";
        } else {
            message = "The change conflicts with existing records.";
        }
        return problem(HttpStatus.CONFLICT, "Conflict", List.of(message));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<String> errors = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage()).toList();
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "Invalid input", errors));
    }

    private static ProblemDetail problem(HttpStatus status, String title, List<String> errors) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, String.join(" ", errors));
        p.setTitle(title);
        p.setProperty("errors", errors);
        return p;
    }
}
