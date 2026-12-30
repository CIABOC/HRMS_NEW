package lk.gov.ciaboc.hrms.attachment;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@Setter
public class Attachment {

    public enum OwnerType { CADRE_REQUEST, STRUCTURE_CHANGE, PERSON_DOCUMENT, PERF_LINE, PERF_APPRAISAL, JOB_APPLICATION, SCHEME_OF_RECRUITMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private OwnerType ownerType;
    private Long ownerId;
    private String fileName;
    private String contentType;
    private long sizeBytes;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String sha256;
    private byte[] content;
    private String uploadedBy;
    private Instant uploadedAt = Instant.now();
}
