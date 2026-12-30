package lk.gov.ciaboc.hrms.vacancy;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VacancyRepository extends JpaRepository<Vacancy, Long> {

    List<Vacancy> findByStatusNotIn(Collection<Vacancy.Status> statuses);

    List<Vacancy> findAllByOrderByIdDesc();

    List<Vacancy> findByAdvertIdOrderById(Long advertId);
}
