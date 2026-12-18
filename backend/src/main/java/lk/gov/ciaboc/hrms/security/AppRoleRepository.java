package lk.gov.ciaboc.hrms.security;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppRoleRepository extends JpaRepository<AppRole, Long> {
    List<AppRole> findByCodeIn(Collection<String> codes);
}
