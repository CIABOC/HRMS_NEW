package lk.gov.ciaboc.hrms.organization;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.establishment.Post;
import lk.gov.ciaboc.hrms.establishment.PostRepository;
import lk.gov.ciaboc.hrms.masterdata.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Readable names for messages, approvals and the audit trail. */
@Component
@RequiredArgsConstructor
public class StructureNames {

    private final OrgUnitVersionRepository unitVersions;
    private final StructureChangeItemRepository items;
    private final PositionCategoryRepository categories;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final PostRepository posts;

    public Lookup load() {
        Map<Long, String> units = new HashMap<>();
        // Units that so far exist only in a draft are named by the draft.
        items.findAll().stream().filter(i -> i.getItemType() == ChangeType.CREATE_UNIT)
                .forEach(i -> units.put(i.getTargetId(), i.getPayload().nameEn()));
        unitVersions.findAll().stream().filter(v -> v.getEffectiveTo() == null).forEach(v -> units.put(v.getUnitId(), v.getNameEn()));
        return new Lookup(units,
                categories.findAll().stream().collect(Collectors.toMap(PositionCategory::getId, PositionCategory::getNameEn)),
                designations.findAll().stream().collect(Collectors.toMap(RefEntity::getId, RefEntity::getNameEn)),
                grades.findAll().stream().collect(Collectors.toMap(RefEntity::getId, RefEntity::getNameEn)),
                posts.findAll().stream().collect(Collectors.toMap(Post::getId, Post::getPostNo)));
    }

    public record Lookup(Map<Long, String> units, Map<Long, String> categories, Map<Long, String> designations,
            Map<Long, String> grades, Map<Long, String> posts) {

        public String unit(Long id) {
            return units.getOrDefault(id, "an unknown unit");
        }

        public String category(Long id) {
            return id == null ? "Uncategorized" : categories.getOrDefault(id, "an unknown category");
        }

        public String line(Long designationId, Long gradeId, Long unitId) {
            return designations.get(designationId) + ", " + grades.get(gradeId) + ", " + unit(unitId);
        }

        public String target(StructureChangeItem i) {
            return switch (i.getItemType().kind()) {
                case UNIT -> unit(i.getTargetId());
                case POST -> posts.get(i.getTargetId());
                case DESIGNATION -> designations.get(i.getTargetId());
                case CATEGORY -> category(i.getTargetId());
            };
        }

        /** Name of the "from" or "to" side of an item; null where the type has none. */
        public String side(StructureChangeItem i, Long id) {
            return switch (i.getItemType()) {
                case MOVE_UNIT, MOVE_POST -> unit(id);
                case SET_REPORTING -> id == null ? "Nobody" : posts.get(id);
                case CATEGORIZE_DESIGNATION -> category(id);
                case MOVE_CATEGORY -> id == null ? "Top level" : category(id);
                case CREATE_UNIT, UPDATE_UNIT, CLOSE_UNIT -> null;
            };
        }
    }
}
