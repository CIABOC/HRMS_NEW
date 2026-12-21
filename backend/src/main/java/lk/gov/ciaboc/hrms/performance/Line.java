package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

/** A responsibility or KPI of one appraisal, with its target, weight and the self and verified achievements. */
@Entity
@Table(name = "perf_line")
@Getter
@Setter
public class Line {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long kpiId;
    private Long objectiveId;
    private String title;
    @Enumerated(EnumType.STRING)
    private Scoring.Measure measure;
    @Enumerated(EnumType.STRING)
    private Scoring.Direction direction;
    private String unitLabel;
    private double target;
    private double weight;
    private Double cap;
    private Double selfActual;
    private Double actual;
    private String selfNote;
    private String supervisorNote;
    private String excludedReason;
    private int sortOrder;
}
