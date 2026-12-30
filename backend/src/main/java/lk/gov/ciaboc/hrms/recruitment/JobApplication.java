package lk.gov.ciaboc.hrms.recruitment;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** An application sent in from the public careers page. Never deleted; only given a status. */
@Entity
@Getter
@Setter
public class JobApplication {

    public enum Status { RECEIVED, SHORTLISTED, NOT_SHORTLISTED, SELECTED, NOT_SELECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String applicationNo;
    private Long advertId;
    private String fullName;
    private String nic;
    private LocalDate dateOfBirth;
    private String gender;
    private String email;
    private String phone;
    private String address;
    private String qualifications;
    private String experience;
    private Instant consentAt;
    private Instant submittedAt = Instant.now();
    private String submittedIp;
    @Enumerated(EnumType.STRING)
    private Status status = Status.RECEIVED;
    private String statusNote;
    private String statusBy;
    private Instant statusAt;
    @Version
    private int version;
}
