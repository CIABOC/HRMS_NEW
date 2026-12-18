package lk.gov.ciaboc.hrms.organization;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@Setter
public class StructureChangeItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long changeSetId;
    @Enumerated(EnumType.STRING)
    private ChangeType itemType;
    private Long targetId;
    private Long fromId;
    private Long toId;
    @JdbcTypeCode(SqlTypes.JSON)
    private UnitData payload;
}
