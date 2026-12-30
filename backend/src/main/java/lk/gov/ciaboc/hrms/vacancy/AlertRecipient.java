package lk.gov.ciaboc.hrms.vacancy;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Who receives vacancy alerts: everyone holding a role, or one named user (requirement 5.3). */
@Entity
@Getter
@Setter
@Table(name = "vacancy_alert_recipient")
public class AlertRecipient {

    public enum Kind { ROLE, USER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private Kind kind;
    private String value;
}
