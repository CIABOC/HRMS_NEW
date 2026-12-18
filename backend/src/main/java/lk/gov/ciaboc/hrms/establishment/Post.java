package lk.gov.ciaboc.hrms.establishment;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** One individually numbered post of the approved establishment. Its unit, supervisor and status are versioned. */
@Entity
@Getter
@Setter
public class Post {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String postNo;
    private Long designationId;
    private Long gradeId;
    private int seqNo;
    private Instant createdAt = Instant.now();
}
