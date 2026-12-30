package lk.gov.ciaboc.hrms.common;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Serializes writes to the official structure, cadre and postings. Rules such as "not above approved cadre" and
 * "no circular reporting" span many rows, so two approvals must never be checked side by side.
 */
@Component
@RequiredArgsConstructor
public class OfficialRecordLock {

    private static final long KEY = 4_810_001L;
    private final EntityManager em;
    private final ApplicationEventPublisher events;

    /** For a change to the official records. Once it commits, the vacancy register is brought up to date. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire() {
        hold();
        events.publishEvent(new StaffingChanged("official records"));
    }

    /** For reading the official records consistently, without changing them. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void hold() {
        em.createNativeQuery("SELECT 1 FROM (SELECT pg_advisory_xact_lock(:key)) l").setParameter("key", KEY).getSingleResult();
    }
}
