package lk.gov.ciaboc.hrms.person;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PdsFieldRepository extends JpaRepository<PdsField, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
