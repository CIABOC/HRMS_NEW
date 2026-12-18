package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A section of the personal data sheet form. Kept as data, so administrators can change the form. */
@Entity
@Getter
@Setter
public class PdsSection {
    public enum Kind { FIELDS, TABLE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String titleEn;
    private String titleSi;
    private String titleTa;
    @Enumerated(EnumType.STRING)
    private Kind kind;
    private boolean linksPersons;
    private String relationship;
    private String help;
    private int sortOrder;
    private boolean active = true;
}
