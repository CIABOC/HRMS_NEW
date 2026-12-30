package lk.gov.ciaboc.hrms.vacancy;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** One message sent for an alert, to one person on one channel, with what happened to it (requirement 5.3). */
@Entity
@Getter
@Setter
@Table(name = "vacancy_alert_delivery")
public class AlertDelivery {

    public enum Channel { IN_APP, EMAIL }

    /** NO_ADDRESS: the user has no official email. NOT_CONFIGURED: email is off or no mail server is set up. */
    public enum Status { PENDING, SENT, FAILED, NO_ADDRESS, NOT_CONFIGURED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long alertId;
    private String username;
    @Enumerated(EnumType.STRING)
    private Channel channel;
    private String address;
    @Enumerated(EnumType.STRING)
    private Status status;
    private int attempts;
    private String lastError;
    private Long notificationId;
    private Instant createdAt = Instant.now();
    private Instant sentAt;
}
