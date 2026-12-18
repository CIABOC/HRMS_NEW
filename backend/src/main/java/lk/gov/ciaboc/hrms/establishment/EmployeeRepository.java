package lk.gov.ciaboc.hrms.establishment;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {
    boolean existsByEmployeeNoIgnoreCase(String employeeNo);

    Optional<Employee> findByPersonId(Long personId);
}
