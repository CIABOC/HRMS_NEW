package lk.gov.ciaboc.hrms.recruitment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Limits how many applications one network address can send in an hour, so the public form cannot be used to flood the
 * system. Kept in memory: a restart clears it, which is acceptable for this purpose.
 */
@Component
@RequiredArgsConstructor
public class ApplicationLimiter {

    static final int PER_HOUR = 10;
    private static final Duration WINDOW = Duration.ofHours(1);

    private final Clock clock;
    private final Map<String, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public void check(String address) {
        Instant now = Instant.now(clock);
        Deque<Instant> times = recent.computeIfAbsent(address == null ? "?" : address, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst().isBefore(now.minus(WINDOW))) times.pollFirst();
            if (times.size() >= PER_HOUR) {
                throw new BusinessException("Too many applications have been sent from this connection. Try again in an hour.");
            }
            times.addLast(now);
        }
        if (recent.size() > 10_000) recent.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                return e.getValue().isEmpty() || e.getValue().peekLast().isBefore(now.minus(WINDOW));
            }
        });
    }
}
