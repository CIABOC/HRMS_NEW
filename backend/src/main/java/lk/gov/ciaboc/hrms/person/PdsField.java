package lk.gov.ciaboc.hrms.person;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** A question on the personal data sheet form. */
@Entity
@Getter
@Setter
public class PdsField {
    public enum Type { TEXT, TEXTAREA, NUMBER, DATE, CHOICE, YES_NO, EMAIL, PHONE }

    /** The person record field an answer keeps up to date. A field with a core is part of the system. */
    public enum Core { TITLE, LAST_NAME, INITIALS, NAMES_BY_INITIALS, GENDER, DATE_OF_BIRTH, NIC_NO, PASSPORT_NO, PERSON_NAME, PERSON_DOB, RELATIONSHIP }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long sectionId;
    private String code;
    private String labelEn;
    private String labelSi;
    private String labelTa;
    @Enumerated(EnumType.STRING)
    private Type fieldType;
    /** The choices, one per line. */
    private String options;
    private boolean required;
    @Enumerated(EnumType.STRING)
    private Core core;
    /** The words printed beside the box on the paper form, one per line, used to find the answer in a scan. */
    private String scanLabels;
    private String help;
    /** Shown only when the answer to this other question (in a table, in the same row) is one of showIfValues. */
    private String showIfField;
    /** One per line. */
    private String showIfValues;
    private int sortOrder;
    private boolean active = true;
}
