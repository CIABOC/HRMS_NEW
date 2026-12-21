package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** An institutional objective (no unit) or a divisional one (a unit), optionally under an institutional one. */
@Entity
@Table(name = "perf_objective")
@Getter
@Setter
public class Objective {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long periodId;
    private Long unitId;
    private Long parentId;
    private String title;
    private String description;
    private int sortOrder;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
