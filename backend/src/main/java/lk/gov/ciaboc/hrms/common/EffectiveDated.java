package lk.gov.ciaboc.hrms.common;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import lombok.Getter;
import lombok.Setter;

/**
 * A record valid for [effectiveFrom, effectiveTo). Null effectiveTo means "until further notice".
 * Old versions are closed, never edited: one replaced on its own start date keeps its row with an empty interval.
 */
@MappedSuperclass
@Getter
@Setter
public abstract class EffectiveDated {

    public static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ENGLISH);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;

    private String createdBy;

    @Column(updatable = false)
    private Instant createdAt = Instant.now();

    public boolean inForceOn(LocalDate date) {
        return !effectiveFrom.isAfter(date) && (effectiveTo == null || effectiveTo.isAfter(date));
    }

    /** True if any part of the validity is on or after the date. */
    public boolean reaches(LocalDate date) {
        return !superseded() && (effectiveTo == null || effectiveTo.isAfter(date));
    }

    public boolean superseded() {
        return effectiveFrom.equals(effectiveTo);
    }

    /** Last day in force, as people read it; null when open-ended or superseded the same day. */
    public LocalDate lastDay() {
        return effectiveTo == null || superseded() ? null : effectiveTo.minusDays(1);
    }

    /** Closes this (open-ended) version because a new one starts on the given date. */
    public void supersedeFrom(LocalDate date, String what) {
        if (effectiveFrom.isAfter(date)) {
            throw new BusinessException(what + " already has a change that takes effect on "
                    + effectiveFrom.format(DISPLAY) + ". Choose that date or a later one.");
        }
        effectiveTo = date;
    }
}
