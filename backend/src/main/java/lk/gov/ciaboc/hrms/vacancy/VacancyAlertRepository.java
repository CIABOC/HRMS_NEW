package lk.gov.ciaboc.hrms.vacancy;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VacancyAlertRepository extends JpaRepository<VacancyAlert, Long> {

    List<VacancyAlert> findByVacancyIdOrderByRaisedAtDescIdDesc(Long vacancyId);

    List<VacancyAlert> findByVacancyIdIn(java.util.Collection<Long> vacancyIds);

    /** Whether an alert at this lead time, or a more urgent one, was already raised for this vacancy date. */
    boolean existsByVacancyIdAndExpectedDateAndLeadDaysLessThanEqual(Long vacancyId, LocalDate expectedDate, int leadDays);
}
