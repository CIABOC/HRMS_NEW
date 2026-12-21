package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Counts only when approved after the employee could respond. Overturned demerits are kept but not counted. */
@Entity
@Table(name = "perf_demerit")
@Getter
@Setter
public class Demerit {
    public enum Status { PROPOSED, APPROVED, OVERTURNED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private LocalDate eventDate;
    private String description;
    private String severity;
    private double points;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PROPOSED;
    private String employeeResponse;
    private String proposedBy;
    private Instant proposedAt = Instant.now();
    private String decidedBy;
    private Instant decidedAt;
    private String decisionNote;
}
