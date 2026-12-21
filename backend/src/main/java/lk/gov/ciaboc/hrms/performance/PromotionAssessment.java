package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.Setter;

/** A saved promotion readiness calculation: decision support, never an entitlement. */
@Entity
@Table(name = "perf_promotion_assessment")
@Getter
@Setter
public class PromotionAssessment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long employeeId;
    private String scheme;
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> breakdown;
    private Double cpi;
    private Double pri;
    private String notes;
    private String assessedBy;
    private Instant assessedAt = Instant.now();
}
