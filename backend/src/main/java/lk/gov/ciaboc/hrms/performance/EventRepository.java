package lk.gov.ciaboc.hrms.performance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EventRepository extends JpaRepository<Event, Long> {
    java.util.List<Event> findByAppraisalIdOrderByIdAsc(Long appraisalId);
}
