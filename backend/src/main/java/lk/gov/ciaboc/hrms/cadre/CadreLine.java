package lk.gov.ciaboc.hrms.cadre;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class CadreLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long designationId;
    private Long gradeId;
    private Long unitId;
}
