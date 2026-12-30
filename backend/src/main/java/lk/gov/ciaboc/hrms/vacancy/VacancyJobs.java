package lk.gov.ciaboc.hrms.vacancy;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.event.TransactionalEventListener;
import lk.gov.ciaboc.hrms.common.StaffingChanged;

/**
 * Keeps the vacancy register current without anyone having to press a button: after every change to postings, posts or
 * adverts, every hour (so that dates coming within a lead time raise their alert), and sends waiting emails every minute.
 * Switched off with hrms.jobs.enabled=false, as the tests do.
 */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "hrms.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class VacancyJobs {

    private final VacancyService vacancies;
    private final AlertMailer mailer;

    @TransactionalEventListener
    public void afterChange(StaffingChanged event) {
        run("after a change to " + event.cause());
    }

    @Scheduled(fixedDelayString = "${hrms.vacancies.sync-interval:PT1H}", initialDelayString = "PT1M")
    public void hourly() {
        run("on schedule");
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT90S")
    public void sendEmails() {
        try {
            int n = mailer.dispatch();
            if (n > 0) log.info("Sent {} vacancy alert emails", n);
        } catch (RuntimeException e) {
            log.error("Sending vacancy alert emails failed", e);
        }
    }

    private void run(String when) {
        try {
            VacancyService.SyncResult r = vacancies.sync();
            if (r.created() + r.changed() + r.filled() + r.cancelled() + r.alerts() > 0) log.info("Vacancy register updated {}: {}", when, r);
        } catch (RuntimeException e) {
            // The change that triggered this is already committed; the next run will catch up.
            log.error("Updating the vacancy register {} failed", when, e);
        }
    }
}
