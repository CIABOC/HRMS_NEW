package lk.gov.ciaboc.hrms.organization;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OrgUnitRepository extends JpaRepository<OrgUnit, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
