package lk.gov.ciaboc.hrms.establishment;

import java.util.Collection;

/** How a post is covered on a date (SRS 3.1.2: permanent, vacant, acting, temporarily covered). */
public enum Coverage {
    PERMANENT, ACTING, TEMPORARY, VACANT, FROZEN, ABOLISHED;

    public static Coverage of(PostStatus status, Collection<PostOccupancy> inForce) {
        if (status == PostStatus.FROZEN) return FROZEN;
        if (status == PostStatus.ABOLISHED) return ABOLISHED;
        if (inForce.stream().anyMatch(o -> o.getBasis() == Basis.PERMANENT)) return PERMANENT;
        if (inForce.stream().anyMatch(o -> o.getBasis() == Basis.ACTING)) return ACTING;
        return inForce.isEmpty() ? VACANT : TEMPORARY;
    }
}
