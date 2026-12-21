package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.Setter;

/** A version of the scoring rules. Drafts are edited; published versions never change. */
@Entity
@Table(name = "perf_policy_version")
@Getter
@Setter
public class PolicyVersion {
    public enum Status { DRAFT, PUBLISHED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private int versionNo;
    @Enumerated(EnumType.STRING)
    private Status status;
    private LocalDate effectiveFrom;
    @JdbcTypeCode(SqlTypes.JSON)
    private PolicyConfig config;
    private String note;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String publishedBy;
    private Instant publishedAt;
}
