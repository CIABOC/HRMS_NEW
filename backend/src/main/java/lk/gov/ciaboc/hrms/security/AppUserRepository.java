package lk.gov.ciaboc.hrms.security;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByUsernameIgnoreCase(String username);

    Optional<AppUser> findBySsoSubject(String ssoSubject);

    Optional<AppUser> findByEmployeeId(Long employeeId);
}
