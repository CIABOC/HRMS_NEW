package lk.gov.ciaboc.hrms.organization;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PositionCategoryRepository extends JpaRepository<PositionCategory, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
