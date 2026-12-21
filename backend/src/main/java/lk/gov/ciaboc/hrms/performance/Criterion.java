package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "perf_criterion")
@Getter
@Setter
public class Criterion {
    public enum Component { BEHAVIOUR, DEVELOPMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String name;
    private String description;
    @Enumerated(EnumType.STRING)
    private Component component;
    private boolean active = true;
    private String updatedBy;
    private Instant updatedAt = Instant.now();
}
