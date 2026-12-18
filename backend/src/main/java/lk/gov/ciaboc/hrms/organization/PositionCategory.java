package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class PositionCategory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String nameEn;
    private String nameSi;
    private String nameTa;
    private boolean closed;
    private String createdBy;
    private Instant createdAt = Instant.now();
}
