package lk.gov.ciaboc.hrms.establishment;

import jakarta.persistence.*;
import java.time.LocalDate;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class PostVersion extends EffectiveDated {
    private Long postId;
    private Long unitId;
    private Long reportsToId;
    @Enumerated(EnumType.STRING)
    private PostStatus status;
    /** Number of the request, or the event, that led to this version. */
    private String source;

    public static PostVersion of(Long postId, Long unitId, Long reportsToId, PostStatus status, LocalDate from, String source, String by) {
        PostVersion v = new PostVersion();
        v.postId = postId;
        v.unitId = unitId;
        v.reportsToId = reportsToId;
        v.status = status;
        v.source = source;
        v.setEffectiveFrom(from);
        v.setCreatedBy(by);
        return v;
    }
}
