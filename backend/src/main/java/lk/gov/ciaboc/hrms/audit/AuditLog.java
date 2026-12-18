package lk.gov.ciaboc.hrms.audit;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Getter
@Setter
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Instant occurredAt = Instant.now();
    private String username;
    private String action;
    private String entityType;
    private Long entityId;
    private String summary;
    private String reason;
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> details;
    private String ipAddress;
}
