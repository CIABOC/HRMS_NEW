package lk.gov.ciaboc.hrms.person;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonDocumentRepository extends JpaRepository<PersonDocument, Long> {
    List<PersonDocument> findByPersonIdOrderById(Long personId);

    boolean existsByDocumentTypeId(Long documentTypeId);
}
