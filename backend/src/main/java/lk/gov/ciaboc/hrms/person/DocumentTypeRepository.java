package lk.gov.ciaboc.hrms.person;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentTypeRepository extends JpaRepository<DocumentType, Long> {
    boolean existsByCodeIgnoreCase(String code);
}
