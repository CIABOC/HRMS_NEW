package lk.gov.ciaboc.hrms.common;

import java.util.List;
import lombok.Getter;

/** A business rule was broken. The messages are written for the end user. */
@Getter
public class BusinessException extends RuntimeException {

    private final List<String> messages;

    public BusinessException(String message) {
        this(List.of(message));
    }

    public BusinessException(List<String> messages) {
        super(String.join(" ", messages));
        this.messages = List.copyOf(messages);
    }
}
