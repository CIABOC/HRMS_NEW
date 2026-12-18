package lk.gov.ciaboc.hrms.common;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Year;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RequestNumbers {

    private final EntityManager em;
    private final Clock clock;

    public String next(String prefix) {
        Number n = (Number) em.createNativeQuery("SELECT nextval('request_no_seq')").getSingleResult();
        return "%s-%d-%05d".formatted(prefix, Year.now(clock).getValue(), n.longValue());
    }
}
