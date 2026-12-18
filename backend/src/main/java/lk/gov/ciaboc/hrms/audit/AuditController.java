package lk.gov.ciaboc.hrms.audit;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('AUDIT_VIEW')")
public class AuditController {

    private final AuditLogRepository repository;

    public record AuditPage(List<AuditLog> rows, long total, int page, int pages) {}

    @GetMapping
    public AuditPage search(@RequestParam(defaultValue = "") String entityType, @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "0") int page) {
        Page<AuditLog> p = repository.search(entityType, q.trim(), PageRequest.of(Math.max(page, 0), 50));
        return new AuditPage(p.getContent(), p.getTotalElements(), p.getNumber(), p.getTotalPages());
    }
}
