package lk.gov.ciaboc.hrms.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** A user holds a role for [effectiveFrom, effectiveTo), optionally only within one unit. Closed, never deleted. */
@Entity
@Getter
@Setter
public class RoleAssignment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id")
    private Long userId;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "role_id")
    private AppRole role;

    /** Null: the whole Commission. */
    private Long unitId;
    private LocalDate effectiveFrom;
    /** Exclusive; null means until further notice. */
    private LocalDate effectiveTo;
    private String reason;
    private String assignedBy;
    private Instant assignedAt = Instant.now();
    private String endedBy;
    private Instant endedAt;
    private String endReason;

    public boolean inForceOn(LocalDate date) {
        return !effectiveFrom.isAfter(date) && (effectiveTo == null || effectiveTo.isAfter(date));
    }

    /** In force on the date, or starting later. */
    public boolean reaches(LocalDate date) {
        return effectiveTo == null || effectiveTo.isAfter(date);
    }
}
