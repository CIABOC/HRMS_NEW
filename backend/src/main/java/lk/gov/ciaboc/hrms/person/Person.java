package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Anyone the Commission keeps records about. The person number never changes, whatever part they play. */
@Entity
@Getter
@Setter
public class Person {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String personNo;
    private String title;
    private String initials;
    private String lastName;
    private String namesByInitials;
    private String fullName;
    private String nameWithInitials;
    private String gender;
    private LocalDate dateOfBirth;
    private String nicNo;
    private String passportNo;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long rowVersion;
}
