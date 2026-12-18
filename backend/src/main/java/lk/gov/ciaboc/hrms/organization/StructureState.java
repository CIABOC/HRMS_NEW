package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lombok.Getter;
import lombok.Setter;

/**
 * The whole structure on one date, held in memory: either the official one, or the official one with the items of a
 * change set laid over it. The same object feeds the organization chart, the validator and the approval step, so what
 * the user sees in a draft is exactly what is checked and what becomes official.
 */
@Getter
public class StructureState {

    @Getter
    @Setter
    public static class UnitNode {
        private final Long id;
        private UnitData data;
        private boolean active;
        private String change;

        public UnitNode(Long id, UnitData data, boolean active) {
            this.id = id;
            this.data = data;
            this.active = active;
        }
    }

    @Getter
    @Setter
    public static class PostNode {
        private final Long id;
        private final String postNo;
        private final Long designationId;
        private final Long gradeId;
        private Long unitId;
        private Long reportsToId;
        private PostStatus status;
        private String change;

        public PostNode(Long id, String postNo, Long designationId, Long gradeId, Long unitId, Long reportsToId, PostStatus status) {
            this.id = id;
            this.postNo = postNo;
            this.designationId = designationId;
            this.gradeId = gradeId;
            this.unitId = unitId;
            this.reportsToId = reportsToId;
            this.status = status;
        }
    }

    private final LocalDate date;
    private final Map<Long, UnitNode> units = new TreeMap<>();
    private final Map<Long, PostNode> posts = new TreeMap<>();
    /** category id to parent category id (null = top level) */
    private final Map<Long, Long> categoryParents = new TreeMap<>();
    /** designation id to category id; designations without a category are absent */
    private final Map<Long, Long> designationCategories = new TreeMap<>();
    private final Set<Long> changedCategories = new HashSet<>();
    private final Set<Long> changedDesignations = new HashSet<>();

    public StructureState(LocalDate date) {
        this.date = date;
    }

    /** Applies draft items. Items whose target does not exist on this date are skipped; the validator reports them. */
    public void overlay(Collection<StructureChangeItem> items) {
        for (StructureChangeItem i : items) {
            switch (i.getItemType()) {
                case CREATE_UNIT -> {
                    UnitNode n = new UnitNode(i.getTargetId(), i.getPayload(), true);
                    n.setChange("NEW");
                    units.put(n.getId(), n);
                }
                case UPDATE_UNIT -> unit(i, "UPDATED", n -> n.setData(n.getData().withDetails(i.getPayload())));
                case MOVE_UNIT -> unit(i, "MOVED", n -> n.setData(n.getData().withParent(i.getToId())));
                case CLOSE_UNIT -> unit(i, "CLOSED", n -> n.setActive(false));
                case MOVE_POST -> post(i, "MOVED", p -> p.setUnitId(i.getToId()));
                case SET_REPORTING -> post(i, "REPORTING", p -> p.setReportsToId(i.getToId()));
                case CATEGORIZE_DESIGNATION -> {
                    if (i.getToId() == null) designationCategories.remove(i.getTargetId());
                    else designationCategories.put(i.getTargetId(), i.getToId());
                    changedDesignations.add(i.getTargetId());
                }
                case MOVE_CATEGORY -> {
                    if (categoryParents.containsKey(i.getTargetId())) {
                        categoryParents.put(i.getTargetId(), i.getToId());
                        changedCategories.add(i.getTargetId());
                    }
                }
            }
        }
    }

    private void unit(StructureChangeItem i, String change, java.util.function.Consumer<UnitNode> edit) {
        UnitNode n = units.get(i.getTargetId());
        if (n == null) return;
        edit.accept(n);
        n.setChange(change);
    }

    private void post(StructureChangeItem i, String change, java.util.function.Consumer<PostNode> edit) {
        PostNode p = posts.get(i.getTargetId());
        if (p == null) return;
        edit.accept(p);
        if (!"MOVED".equals(p.getChange())) p.setChange(change);
    }

    public Long unitParent(Long unitId) {
        UnitNode n = units.get(unitId);
        return n == null ? null : n.getData().parentId();
    }

    public Long supervisor(Long postId) {
        PostNode p = posts.get(postId);
        return p == null ? null : p.getReportsToId();
    }

    /** True if following the parents from this record leads back to a record already visited. */
    public static boolean isCircular(Long start, Function<Long, Long> parentOf) {
        Set<Long> seen = new HashSet<>();
        for (Long id = start; id != null; id = parentOf.apply(id)) {
            if (!seen.add(id)) return true;
        }
        return false;
    }

    /** The unit itself or its nearest ancestor of the given type; null if there is none. */
    public Long ancestorOfType(Long unitId, Long typeId) {
        Set<Long> seen = new HashSet<>();
        for (Long id = unitId; id != null && seen.add(id); id = unitParent(id)) {
            UnitNode n = units.get(id);
            if (n != null && typeId.equals(n.getData().typeId())) return id;
        }
        return null;
    }
}
