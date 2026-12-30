package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** A document filed in a personal file. Its pages are attachments owned by it. */
@Entity
@Getter
@Setter
public class PersonDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long personId;
    private Long documentTypeId;
    private LocalDate documentDate;
    private String referenceNo;
    private String remarks;
    private String createdBy;
    private Instant createdAt = Instant.now();
    /** A document filed by mistake is voided, never deleted: it and its pages stay on record. */
    private String voidedBy;
    private Instant voidedAt;
    private String voidReason;

    public boolean isVoided() {
        return voidedAt != null;
    }
}
