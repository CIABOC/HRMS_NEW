package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.establishment.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Loads every official version in force on or after a date, and rebuilds the structure for any such date. */
@Component
@RequiredArgsConstructor
public class StructureRecords {

    private final OrgUnitRepository units;
    private final OrgUnitVersionRepository unitVersions;
    private final PositionCategoryVersionRepository categoryVersions;
    private final DesignationCategoryRepository designationCategories;
    private final PostRepository posts;
    private final PostVersionRepository postVersions;

    @Transactional(readOnly = true)
    public Timeline from(LocalDate date) {
        return new Timeline(date,
                units.findAll().stream().collect(Collectors.toMap(OrgUnit::getId, OrgUnit::getCode)),
                unitVersions.findReaching(date), categoryVersions.findReaching(date), designationCategories.findReaching(date),
                posts.findAll().stream().collect(Collectors.toMap(Post::getId, p -> p)), postVersions.findReaching(date));
    }

    public StructureState on(LocalDate date) {
        return from(date).on(date);
    }

    @RequiredArgsConstructor
    public static class Timeline {
        private final LocalDate start;
        private final Map<Long, String> unitCodes;
        private final List<OrgUnitVersion> unitVersions;
        private final List<PositionCategoryVersion> categoryVersions;
        private final List<DesignationCategory> designationCategories;
        private final Map<Long, Post> posts;
        private final List<PostVersion> postVersions;

        public LocalDate start() {
            return start;
        }

        public StructureState on(LocalDate date) {
            StructureState s = new StructureState(date);
            for (OrgUnitVersion v : unitVersions) {
                if (!v.inForceOn(date)) continue;
                UnitData data = new UnitData(unitCodes.get(v.getUnitId()), v.getNameEn(), v.getNameSi(), v.getNameTa(), v.getTypeId(),
                        v.getParentId(), v.getLocationId(), v.getCostCentreId());
                s.getUnits().put(v.getUnitId(), new StructureState.UnitNode(v.getUnitId(), data, v.getStatus() == UnitStatus.ACTIVE));
            }
            for (PositionCategoryVersion v : categoryVersions) {
                if (v.inForceOn(date)) s.getCategoryParents().put(v.getCategoryId(), v.getParentId());
            }
            for (DesignationCategory v : designationCategories) {
                if (v.inForceOn(date) && v.getCategoryId() != null) s.getDesignationCategories().put(v.getDesignationId(), v.getCategoryId());
            }
            for (PostVersion v : postVersions) {
                if (!v.inForceOn(date)) continue;
                Post p = posts.get(v.getPostId());
                s.getPosts().put(p.getId(), new StructureState.PostNode(p.getId(), p.getPostNo(), p.getDesignationId(), p.getGradeId(),
                        v.getUnitId(), v.getReportsToId(), v.getStatus()));
            }
            return s;
        }

        /** The start date and every later date on which something official is already scheduled to change. */
        public SortedSet<LocalDate> turningPoints() {
            SortedSet<LocalDate> dates = new TreeSet<>();
            dates.add(start);
            Stream.of(unitVersions, categoryVersions, designationCategories, postVersions).flatMap(List::stream)
                    .map(v -> ((EffectiveDated) v).getEffectiveFrom()).filter(d -> d.isAfter(start)).forEach(dates::add);
            return dates;
        }

        /** The date of an already scheduled later change to this record, if any. */
        public Optional<LocalDate> laterChange(ChangeType.Kind kind, Long id) {
            Stream<? extends EffectiveDated> s = switch (kind) {
                case UNIT -> unitVersions.stream().filter(v -> v.getUnitId().equals(id));
                case CATEGORY -> categoryVersions.stream().filter(v -> v.getCategoryId().equals(id));
                case DESIGNATION -> designationCategories.stream().filter(v -> v.getDesignationId().equals(id));
                case POST -> postVersions.stream().filter(v -> v.getPostId().equals(id));
            };
            return s.map(EffectiveDated::getEffectiveFrom).filter(d -> d.isAfter(start)).max(Comparator.naturalOrder());
        }
    }
}
