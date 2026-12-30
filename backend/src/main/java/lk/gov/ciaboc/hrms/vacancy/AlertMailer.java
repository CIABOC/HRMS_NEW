package lk.gov.ciaboc.hrms.vacancy;

import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the vacancy alert emails waiting in the delivery table. Sending happens outside the transaction that raised the
 * alert, so a slow or failing mail server never holds up the HRMS; failures are retried and the outcome is recorded.
 */
@Slf4j
@Component
public class AlertMailer {

    static final int MAX_ATTEMPTS = 5;

    private final ObjectProvider<JavaMailSender> sender;
    private final AlertDeliveryRepository deliveries;
    private final VacancyAlertRepository alerts;
    private final TransactionTemplate tx;
    private final String host;
    private final String from;
    private final String appUrl;

    public AlertMailer(ObjectProvider<JavaMailSender> sender, AlertDeliveryRepository deliveries, VacancyAlertRepository alerts,
            TransactionTemplate tx, @Value("${spring.mail.host:}") String host, @Value("${hrms.mail.from:}") String from,
            @Value("${hrms.app-url:}") String appUrl) {
        this.sender = sender;
        this.deliveries = deliveries;
        this.alerts = alerts;
        this.tx = tx;
        this.host = host;
        this.from = from;
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    /** A mail server and a sender address are both set. */
    public boolean configured() {
        return !host.isBlank() && !from.isBlank() && sender.getIfAvailable() != null;
    }

    /** Sends what is waiting. Returns how many were sent. */
    public int dispatch() {
        if (!configured()) return 0;
        List<Long> waiting = tx.execute(s -> deliveries.findTop50ByStatusOrderById(AlertDelivery.Status.PENDING).stream()
                .map(AlertDelivery::getId).toList());
        int sent = 0;
        for (Long id : waiting == null ? List.<Long>of() : waiting) {
            if (Boolean.TRUE.equals(tx.execute(s -> sendOne(id)))) sent++;
        }
        return sent;
    }

    private boolean sendOne(Long id) {
        AlertDelivery d = deliveries.findById(id).orElse(null);
        if (d == null || d.getStatus() != AlertDelivery.Status.PENDING) return false;
        VacancyAlert a = alerts.findById(d.getAlertId()).orElseThrow();
        d.setAttempts(d.getAttempts() + 1);
        try {
            SimpleMailMessage m = new SimpleMailMessage();
            m.setFrom(from);
            m.setTo(d.getAddress());
            m.setSubject("[HRMS] " + a.getTitle());
            m.setText(body(a));
            sender.getObject().send(m);
            d.setStatus(AlertDelivery.Status.SENT);
            d.setSentAt(Instant.now());
            d.setLastError(null);
            return true;
        } catch (RuntimeException e) {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            d.setLastError(why.length() > 1000 ? why.substring(0, 1000) : why);
            if (d.getAttempts() >= MAX_ATTEMPTS) d.setStatus(AlertDelivery.Status.FAILED);
            log.warn("Vacancy alert email {} to {} failed (attempt {}): {}", id, d.getUsername(), d.getAttempts(), why);
            return false;
        }
    }

    private String body(VacancyAlert a) {
        String link = appUrl.isBlank() ? "Open the HRMS and go to Vacancies." : "Open it in the HRMS: " + appUrl + "/vacancies/" + a.getVacancyId();
        return """
                Vacancy alert from the CIABOC Human Resource Management System

                %s

                %s

                You receive this message because you are named to receive vacancy alerts. Please do not reply to it.
                """.formatted(a.getTitle(), link);
    }
}
