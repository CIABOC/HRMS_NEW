package lk.gov.ciaboc.hrms.organization;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StructureChangeItemRepository extends JpaRepository<StructureChangeItem, Long> {
    List<StructureChangeItem> findByChangeSetIdOrderById(Long changeSetId);

    Optional<StructureChangeItem> findByChangeSetIdAndItemTypeAndTargetId(Long changeSetId, ChangeType type, Long targetId);

    long countByChangeSetId(Long changeSetId);
}
