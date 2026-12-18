package lk.gov.ciaboc.hrms.organization;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.cadre.CadreLedger;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.masterdata.*;
import lk.gov.ciaboc.hrms.organization.StructureState.PostNode;
import lk.gov.ciaboc.hrms.organization.StructureState.UnitNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Checks a draft against the official structure on its effective date and on every later scheduled change. */
@Component
@RequiredArgsConstructor
public class StructureValidator {

    private final StructureRecords records;
    private final StructureNames structureNames;
    private final OrgUnitTypeRepository unitTypes;
    private final LocationRepository locations;
    private final CostCentreRepository costCentres;
    private final PositionCategoryRepository categories;
    private final CadreLedger ledger;

    /** Returns the reasons, in plain words, why the items cannot take effect on the date. Empty means valid. */
    public List<String> validate(LocalDate date, List<StructureChangeItem> items) {
        if (items.isEmpty()) return List.of();
        Set<String> issues = new LinkedHashSet<>();
        StructureRecords.Timeline timeline = records.from(date);
        StructureNames.Lookup names = structureNames.load();

        StructureState official = timeline.on(date);
        for (StructureChangeItem i : items) checkAgainstOfficial(i, official, timeline, names, issues);

        Map<Long, OrgUnitType> types = unitTypes.findAll().stream().collect(Collectors.toMap(RefEntity::getId, t -> t));
        Set<Long> closedCategories = categories.findAll().stream().filter(PositionCategory::isClosed)
                .map(PositionCategory::getId).collect(Collectors.toSet());
        for (LocalDate d : timeline.turningPoints()) {
            StructureState s = timeline.on(d);
            s.overlay(items);
            Set<String> found = new LinkedHashSet<>();
            checkUnits(s, types, names, found);
            checkPosts(s, items, names, found);
            checkCategories(s, items, closedCategories, names, found);
            if (d.equals(date)) {
                issues.addAll(found);
            } else if (issues.isEmpty()) {
                found.forEach(m -> issues.add(m + " This would happen on " + d.format(EffectiveDated.DISPLAY)
                        + ", when another approved change takes effect."));
            }
        }
        return List.copyOf(issues);
    }

    private void checkAgainstOfficial(StructureChangeItem i, StructureState official, StructureRecords.Timeline timeline,
            StructureNames.Lookup names, Set<String> issues) {
        String target = names.target(i);
        timeline.laterChange(i.getItemType().kind(), i.getTargetId()).ifPresent(later ->
                issues.add(target + " already has a change that takes effect on " + later.format(EffectiveDated.DISPLAY)
                        + ". Choose that date or a later one."));
        switch (i.getItemType()) {
            case CREATE_UNIT -> checkReferences(i.getPayload(), issues);
            case UPDATE_UNIT, MOVE_UNIT, CLOSE_UNIT -> {
                UnitNode n = official.getUnits().get(i.getTargetId());
                if (n == null || !n.isActive()) {
                    issues.add(target + " is not an active unit on this date.");
                    return;
                }
                if (i.getItemType() == ChangeType.UPDATE_UNIT) checkReferences(i.getPayload(), issues);
                else if (n.getData().parentId() == null) issues.add(target + " is the top of the structure and cannot be moved or closed.");
                if (i.getItemType() == ChangeType.MOVE_UNIT) stale(i, n.getData().parentId(), target, issues);
            }
            case MOVE_POST, SET_REPORTING -> {
                PostNode p = official.getPosts().get(i.getTargetId());
                if (p == null || p.getStatus() != PostStatus.ACTIVE) {
                    issues.add("Post " + target + " is not an active post on this date.");
                    return;
                }
                if (i.getItemType() == ChangeType.SET_REPORTING) {
                    stale(i, p.getReportsToId(), "Post " + target, issues);
                    return;
                }
                stale(i, p.getUnitId(), "Post " + target, issues);
                long active = official.getPosts().values().stream().filter(o -> o.getStatus() == PostStatus.ACTIVE
                        && o.getUnitId().equals(p.getUnitId()) && o.getDesignationId().equals(p.getDesignationId())
                        && o.getGradeId().equals(p.getGradeId())).count();
                if (active > ledger.approved(p.getDesignationId(), p.getGradeId(), p.getUnitId())) {
                    issues.add("Post " + target + " belongs to a cadre that is over its approved number. Resolve the excess before moving posts.");
                }
                for (Long unitId : Arrays.asList(p.getUnitId(), i.getToId())) {
                    CadreLedger.Line line = new CadreLedger.Line(p.getDesignationId(), p.getGradeId(), unitId);
                    ledger.laterChange(line, timeline.start()).ifPresent(later -> issues.add("The cadre of "
                            + names.line(line.designationId(), line.gradeId(), unitId) + " already changes on " + later
                            + ". Choose that date or a later one."));
                }
            }
            case CATEGORIZE_DESIGNATION -> stale(i, official.getDesignationCategories().get(i.getTargetId()), target, issues);
            case MOVE_CATEGORY -> {
                if (!official.getCategoryParents().containsKey(i.getTargetId())) issues.add(target + " does not exist yet on this date.");
                else stale(i, official.getCategoryParents().get(i.getTargetId()), target, issues);
            }
        }
    }

    private static void stale(StructureChangeItem i, Long officialNow, String target, Set<String> issues) {
        if (!Objects.equals(i.getFromId(), officialNow)) {
            issues.add(target + " was changed officially after this draft was made. Undo that item and make the change again.");
        }
    }

    private void checkReferences(UnitData d, Set<String> issues) {
        if (d.locationId() != null && locations.findById(d.locationId()).filter(RefEntity::isActive).isEmpty()) {
            issues.add("The location chosen for " + d.nameEn() + " is not active.");
        }
        if (d.costCentreId() != null && costCentres.findById(d.costCentreId()).filter(RefEntity::isActive).isEmpty()) {
            issues.add("The cost centre chosen for " + d.nameEn() + " is not active.");
        }
    }

    private void checkUnits(StructureState s, Map<Long, OrgUnitType> types, StructureNames.Lookup names, Set<String> issues) {
        long roots = 0;
        for (UnitNode n : s.getUnits().values()) {
            if (!n.isActive()) continue;
            UnitData d = n.getData();
            if (d.parentId() == null) {
                if (++roots > 1) issues.add(d.nameEn() + " must be placed under another unit.");
                continue;
            }
            UnitNode parent = s.getUnits().get(d.parentId());
            String parentName = parent == null ? names.unit(d.parentId()) : parent.getData().nameEn();
            if (StructureState.isCircular(n.getId(), s::unitParent)) {
                issues.add(d.nameEn() + " cannot be under " + parentName + ", because that would make a circular hierarchy.");
                continue;
            }
            if (parent == null || !parent.isActive()) {
                issues.add(d.nameEn() + " cannot be under " + parentName + ", because that unit is closed or does not exist on this date.");
                continue;
            }
            OrgUnitType type = types.get(d.typeId());
            OrgUnitType parentType = types.get(parent.getData().typeId());
            if (type == null) issues.add("Choose a unit type for " + d.nameEn() + ".");
            else if (!type.mayBeUnder(parentType)) {
                issues.add(d.nameEn() + " is a " + type.getNameEn() + " and cannot be placed under the " + parentType.getNameEn()
                        + " " + parentName + ".");
            }
        }
    }

    private void checkPosts(StructureState s, List<StructureChangeItem> items, StructureNames.Lookup names, Set<String> issues) {
        Map<Long, Long> strandedPerUnit = new TreeMap<>();
        for (PostNode p : s.getPosts().values()) {
            if (p.getStatus() != PostStatus.ACTIVE) continue;
            UnitNode unit = s.getUnits().get(p.getUnitId());
            if (unit == null || !unit.isActive()) strandedPerUnit.merge(p.getUnitId(), 1L, Long::sum);
        }
        strandedPerUnit.forEach((unitId, count) -> issues.add(names.unit(unitId) + " is closed or does not exist on this date, but would hold "
                + count + (count == 1 ? " approved post." : " approved posts.")));
        // Closing a unit abolishes the frozen posts left in it, so nobody may still report to one of those.
        for (PostNode p : s.getPosts().values()) {
            PostNode boss = p.getStatus() == PostStatus.ACTIVE && p.getReportsToId() != null ? s.getPosts().get(p.getReportsToId()) : null;
            UnitNode bossUnit = boss == null || boss.getStatus() != PostStatus.FROZEN ? null : s.getUnits().get(boss.getUnitId());
            if (bossUnit != null && !bossUnit.isActive()) {
                issues.add("Post " + p.getPostNo() + " reports to frozen post " + boss.getPostNo() + " in " + bossUnit.getData().nameEn()
                        + ". Change its reporting line before closing the unit.");
            }
        }
        for (StructureChangeItem i : items) {
            if (i.getItemType() != ChangeType.SET_REPORTING || i.getToId() == null) continue;
            PostNode supervisor = s.getPosts().get(i.getToId());
            if (supervisor == null || supervisor.getStatus() == PostStatus.ABOLISHED) {
                issues.add("Post " + names.target(i) + " cannot report to " + names.side(i, i.getToId()) + ", because that post does not exist on this date.");
            } else if (StructureState.isCircular(i.getTargetId(), s::supervisor)) {
                issues.add("Post " + names.target(i) + " cannot report to " + supervisor.getPostNo() + ", because that would make a circular reporting line.");
            }
        }
    }

    private void checkCategories(StructureState s, List<StructureChangeItem> items, Set<Long> closed, StructureNames.Lookup names, Set<String> issues) {
        for (StructureChangeItem i : items) {
            boolean move = i.getItemType() == ChangeType.MOVE_CATEGORY;
            if ((!move && i.getItemType() != ChangeType.CATEGORIZE_DESIGNATION) || i.getToId() == null) continue;
            String what = names.target(i) + " cannot be placed in " + names.category(i.getToId());
            if (!s.getCategoryParents().containsKey(i.getToId())) issues.add(what + ", because that category does not exist on this date.");
            else if (closed.contains(i.getToId())) issues.add(what + ", because that category is closed.");
            else if (move && StructureState.isCircular(i.getTargetId(), s.getCategoryParents()::get)) {
                issues.add(what + ", because that would make a circular hierarchy.");
            }
        }
    }
}
