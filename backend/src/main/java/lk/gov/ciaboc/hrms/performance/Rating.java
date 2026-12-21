package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "perf_rating")
@Getter
@Setter
public class Rating {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long criterionId;
    private String name;
    @Enumerated(EnumType.STRING)
    private Criterion.Component component;
    private double weight;
    private Double selfScore;
    private Double score;
    private String note;
}
