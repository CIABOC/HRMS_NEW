package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** One configuration of a process's approval path. A request keeps the version it started with (BR-12). */
@Entity
@Getter
@Setter
public class WorkflowVersion {
    public enum Status { DRAFT, PUBLISHED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String processCode;
    private int versionNo;
    @Enumerated(EnumType.STRING)
    private Status status;
    private LocalDate effectiveFrom;
    private String note;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String publishedBy;
    private Instant publishedAt;
}
