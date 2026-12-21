package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** A KPI in the library. Appraisals copy it, so changing it never alters an existing appraisal. */
@Entity
@Table(name = "perf_kpi")
@Getter
@Setter
public class Kpi {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String name;
    private String description;
    private String jobFamily;
    @Enumerated(EnumType.STRING)
    private Scoring.Measure measure;
    @Enumerated(EnumType.STRING)
    private Scoring.Direction direction;
    private String unitLabel;
    private Double defaultTarget;
    private Double cap;
    private boolean active = true;
    private String updatedBy;
    private Instant updatedAt = Instant.now();
}
