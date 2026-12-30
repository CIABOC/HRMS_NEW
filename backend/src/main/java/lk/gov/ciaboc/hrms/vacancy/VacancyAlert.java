package lk.gov.ciaboc.hrms.vacancy;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** An alert raised for a vacancy at one of the lead times. */
@Entity
@Getter
@Setter
@Table(name = "vacancy_alert")
public class VacancyAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long vacancyId;
    private int leadDays;
    private LocalDate expectedDate;
    private String title;
    private Instant raisedAt = Instant.now();
}
