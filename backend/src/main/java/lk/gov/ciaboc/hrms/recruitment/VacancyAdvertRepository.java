package lk.gov.ciaboc.hrms.recruitment;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface VacancyAdvertRepository extends JpaRepository<VacancyAdvert, Long> {

    List<VacancyAdvert> findAllByOrderByIdDesc();

    Optional<VacancyAdvert> findByAdvertNo(String advertNo);

    List<VacancyAdvert> findByStatusAndClosingDateGreaterThanEqualOrderByClosingDateAscIdAsc(VacancyAdvert.Status status, LocalDate today);

    /** Adverts in one of these statuses that hold one of these posts, other than the given advert. */
    @Query("""
            select distinct a from VacancyAdvert a join a.postIds p
            where p in :postIds and a.status in :statuses and a.id <> :except""")
    List<VacancyAdvert> findHolding(Collection<Long> postIds, Collection<VacancyAdvert.Status> statuses, Long except);
}
