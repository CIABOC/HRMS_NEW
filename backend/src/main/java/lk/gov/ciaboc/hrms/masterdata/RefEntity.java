package lk.gov.ciaboc.hrms.masterdata;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Shape shared by all simple reference lists. */
@MappedSuperclass
@Getter
@Setter
public abstract class RefEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String nameEn;
    private String nameSi;
    private String nameTa;
    private int sortOrder;
    private boolean active = true;
}
