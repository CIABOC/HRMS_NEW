package lk.gov.ciaboc.hrms.person;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PersonRelationRepository extends JpaRepository<PersonRelation, Long> {
    List<PersonRelation> findByPersonId(Long personId);

    List<PersonRelation> findByRelatedPersonId(Long relatedPersonId);
}
