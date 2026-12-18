package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** A person being considered for appointment. */
@Entity
@Getter
@Setter
public class Candidate {
    public enum Status { ACTIVE, APPOINTED, WITHDRAWN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long personId;
    @Enumerated(EnumType.STRING)
    private Status status = Status.ACTIVE;
    private String appliedFor;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
