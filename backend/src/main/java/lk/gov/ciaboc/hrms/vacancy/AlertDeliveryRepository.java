package lk.gov.ciaboc.hrms.vacancy;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AlertDeliveryRepository extends JpaRepository<AlertDelivery, Long> {

    List<AlertDelivery> findByAlertIdInOrderById(Collection<Long> alertIds);

    List<AlertDelivery> findTop50ByStatusOrderById(AlertDelivery.Status status);

    /** Stops the emails not yet sent for a vacancy, once nothing more needs to be said about it. */
    @Modifying
    @Query("""
            update AlertDelivery d set d.status = :cancelled, d.lastError = :reason where d.status = :pending
            and d.alertId in (select a.id from VacancyAlert a where a.vacancyId = :vacancyId)""")
    int cancel(Long vacancyId, String reason, AlertDelivery.Status pending, AlertDelivery.Status cancelled);

    default int cancelPending(Long vacancyId, String reason) {
        return cancel(vacancyId, reason, AlertDelivery.Status.PENDING, AlertDelivery.Status.CANCELLED);
    }
}
