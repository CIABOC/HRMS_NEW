package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One saved state of a personal data sheet. Versions are only ever added. */
@Entity
@Getter
@Setter
public class PersonFileVersion {
    public enum Source { MANUAL, SCAN, SYSTEM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long personId;
    private int versionNo;
    @JdbcTypeCode(SqlTypes.JSON)
    private FileData data;
    @Enumerated(EnumType.STRING)
    private Source source;
    private String note;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
