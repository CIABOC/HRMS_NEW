package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Permanent identity of a unit. A unit proposed in a draft has no version until the draft is approved. */
@Entity
@Getter
@Setter
public class OrgUnit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    /** Left-to-right place among the units beside it on the chart. New units go last. */
    private int sortOrder = 1000;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
