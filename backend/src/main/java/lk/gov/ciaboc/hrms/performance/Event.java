package lk.gov.ciaboc.hrms.performance;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "perf_event")
@Getter
@Setter
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long appraisalId;
    private Instant occurredAt = Instant.now();
    private String username;
    private String action;
    private String fromStatus;
    private String toStatus;
    private String remarks;
}
