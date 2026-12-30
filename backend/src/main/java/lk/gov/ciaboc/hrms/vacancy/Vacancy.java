package lk.gov.ciaboc.hrms.vacancy;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** A post that is, or is about to become, unfilled (requirements 5.1, 5.4). Created and kept up to date by the system. */
@Entity
@Getter
@Setter
public class Vacancy {

    public enum Cause {
        RETIREMENT, RESIGNATION, END_OF_CONTRACT, END_OF_SECONDMENT, END_OF_SERVICE_PERIOD, TERMINATION, DEATH, TRANSFER, PROMOTION,
        CADRE_INCREASE, NEW_POST, OTHER
    }

    /** FORECAST: the holder is still in post. OPEN: unfilled. FROZEN: the post is suspended. FILLED and CANCELLED are final. */
    public enum Status {
        FORECAST, OPEN, ADVERTISED, FILLED, FROZEN, CANCELLED;

        public boolean live() {
            return this != FILLED && this != CANCELLED;
        }

        /** Alerts are only raised while nothing has been done about the vacancy yet. */
        public boolean alerting() {
            return this == FORECAST || this == OPEN;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String vacancyNo;
    private Long postId;
    @Enumerated(EnumType.STRING)
    private Cause cause;
    private Long occupancyId;
    private Long leavingEmployeeId;
    private LocalDate expectedDate;
    private boolean projected;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Long advertId;
    private LocalDate filledOn;
    private Long filledOccupancyId;
    private String closedReason;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @jakarta.persistence.Version
    private int version;
}
