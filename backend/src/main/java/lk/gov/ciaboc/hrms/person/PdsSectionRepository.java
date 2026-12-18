package lk.gov.ciaboc.hrms.person;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PdsSectionRepository extends JpaRepository<PdsSection, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
