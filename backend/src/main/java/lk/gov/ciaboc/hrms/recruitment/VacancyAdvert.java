package lk.gov.ciaboc.hrms.recruitment;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;

/** A job advert for one or more vacant posts of a designation (SRS 3.6, 3.7). */
@Entity
@Getter
@Setter
public class VacancyAdvert {

    public enum Status {
        DRAFT, SUBMITTED, RETURNED, REJECTED, APPROVED, PUBLISHED, CLOSED, WITHDRAWN;

        public boolean editable() {
            return this == DRAFT || this == RETURNED;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String advertNo;
    private String title;
    private Long designationId;
    private Long gradeId;
    private String description;
    private String requirements;
    private String selectionMethod;
    private String salaryScale;
    private LocalDate closingDate;
    /** The approved scheme of recruitment the advert follows. */
    private Long sorId;
    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;
    private String createdBy;
    private Instant createdAt = Instant.now();
    private String submittedBy;
    private Instant submittedAt;
    private String decidedBy;
    private Instant decidedAt;
    private String decisionRemarks;
    private String publishedBy;
    private Instant publishedAt;
    private String closedBy;
    private Instant closedAt;
    private String closeReason;
    @Version
    private int version;

    @ElementCollection
    @CollectionTable(name = "vacancy_advert_post", joinColumns = @JoinColumn(name = "advert_id"))
    @Column(name = "post_id")
    private Set<Long> postIds = new LinkedHashSet<>();

    /** Published and the closing date has not passed: applications are accepted. */
    public boolean acceptsApplications(LocalDate today) {
        return status == Status.PUBLISHED && !closingDate.isBefore(today);
    }
}
