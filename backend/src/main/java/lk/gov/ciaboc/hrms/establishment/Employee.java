package lk.gov.ciaboc.hrms.establishment;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Minimal register until the Person and Employee Master Data modules (SRS 3.2, 3.3) take it over. */
@Entity
@Getter
@Setter
public class Employee {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String employeeNo;
    /** The person this employment belongs to: their personal file. */
    private Long personId;
    private String fullName;
    private String nameWithInitials;
    private boolean active = true;
    private Instant createdAt = Instant.now();
}
