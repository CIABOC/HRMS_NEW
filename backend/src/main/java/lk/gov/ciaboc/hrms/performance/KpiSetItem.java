package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "perf_kpi_set_item")
@Getter
@Setter
public class KpiSetItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long kpiId;
    private Long criterionId;
    private double weight;
    private Double target;
    private int sortOrder;
}
