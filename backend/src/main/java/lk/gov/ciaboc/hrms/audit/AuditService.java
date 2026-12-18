package lk.gov.ciaboc.hrms.audit;

import java.util.Map;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Written in the caller's transaction: a change and its audit record are saved together or not at all. */
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository repository;

    @Transactional
    public void record(String action, String entityType, Long entityId, String summary) {
        recordAs(CurrentUser.name(), action, entityType, entityId, summary, null, null);
    }

    @Transactional
    public void record(String action, String entityType, Long entityId, String summary, String reason, Map<String, Object> details) {
        recordAs(CurrentUser.name(), action, entityType, entityId, summary, reason, details);
    }

    @Transactional
    public void recordAs(String username, String action, String entityType, Long entityId, String summary, String reason,
            Map<String, Object> details) {
        AuditLog a = new AuditLog();
        a.setUsername(username);
        a.setAction(action);
        a.setEntityType(entityType);
        a.setEntityId(entityId);
        a.setSummary(summary);
        a.setReason(reason);
        a.setDetails(details);
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes s) {
            a.setIpAddress(s.getRequest().getRemoteAddr());
        }
        repository.save(a);
    }
}
