package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** A ready-made set of KPIs and criteria for a job family or designation. */
@Entity
@Table(name = "perf_kpi_set")
@Getter
@Setter
public class KpiSet {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String jobFamily;
    private Long designationId;
    private boolean active = true;
    private String updatedBy;
    private Instant updatedAt = Instant.now();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "set_id", nullable = false)
    @OrderBy("sortOrder, id")
    private List<KpiSetItem> items = new ArrayList<>();
}
