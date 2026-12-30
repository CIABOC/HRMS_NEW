package lk.gov.ciaboc.hrms.vacancy;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** The single row of vacancy alert settings (requirement 5.2). Nothing here is fixed in the code. */
@Entity
@Getter
@Setter
@Table(name = "vacancy_setting")
public class VacancySetting {

    @Id
    private Integer id = 1;
    /** Days before the vacancy date, comma-separated. */
    private String leadDays;
    private int retirementAge;
    /** How far ahead the register looks for vacancies. */
    private int horizonDays;
    private boolean emailEnabled;
    private String updatedBy;
    private Instant updatedAt;

    /** The lead times, longest first. */
    public List<Integer> leads() {
        return Arrays.stream(leadDays.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf).distinct()
                .sorted(Comparator.reverseOrder()).toList();
    }
}
