package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** An entry in the personal file checklist. Kept as data, so administrators can change the list. */
@Entity
@Getter
@Setter
public class DocumentType {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String nameEn;
    private String nameSi;
    private String nameTa;
    private Long parentId;
    private boolean required;
    /** Medical, disciplinary and similar documents: only holders of PERSON_RESTRICTED see their details and pages. */
    private boolean restricted;
    private String help;
    private int sortOrder;
    private boolean active = true;
    @Enumerated(EnumType.STRING)
    private FileFormat fileFormat = FileFormat.PDF;

    /** PDF: kept as PDF, scanned images are converted. PDF_OR_IMAGE: PDF, PNG or JPEG kept as uploaded. */
    public enum FileFormat { PDF, PDF_OR_IMAGE }
}
