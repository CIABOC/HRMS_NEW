package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** A spouse or dependant named in a person's file, who is a person of their own. */
@Entity
@Getter
@Setter
public class PersonRelation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long personId;
    private Long relatedPersonId;
    private String relationship;
    private String sectionCode;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
