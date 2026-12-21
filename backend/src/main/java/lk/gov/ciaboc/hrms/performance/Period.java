package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "perf_period")
@Getter
@Setter
public class Period {
    public enum Status { PLANNING, OPEN, CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String name;
    private LocalDate startDate;
    private LocalDate endDate;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Long policyVersionId;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
