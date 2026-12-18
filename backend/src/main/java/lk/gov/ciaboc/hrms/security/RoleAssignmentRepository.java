package lk.gov.ciaboc.hrms.security;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, Long> {
    List<RoleAssignment> findByUserIdOrderByEffectiveFromDescIdDesc(Long userId);

    List<RoleAssignment> findByRoleId(Long roleId);
}
