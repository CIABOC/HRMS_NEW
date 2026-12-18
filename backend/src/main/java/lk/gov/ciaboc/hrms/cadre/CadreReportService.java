package lk.gov.ciaboc.hrms.cadre;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.masterdata.OrgUnitType;
import lk.gov.ciaboc.hrms.masterdata.OrgUnitTypeRepository;
import lk.gov.ciaboc.hrms.organization.StructureNames;
import lk.gov.ciaboc.hrms.organization.StructureRecords;
import lk.gov.ciaboc.hrms.organization.StructureState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cadre versus actual on any date, and the history of approved numbers (requirements 6.6 and 6.7). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CadreReportService {

    public enum GroupBy { LINE, DESIGNATION, GRADE, UNIT, DIVISION }

    private final CadreLineRepository lines;
    private final CadreVersionRepository versions;
    private final StructureRecords structure;
    private final StructureNames structureNames;
    private final PostOccupancyRepository occupancies;
    private final OrgUnitTypeRepository unitTypes;

    public record Row(Long designationId, Long gradeId, Long unitId, String designation, String grade, String unit, int approved, int filled,
            int vacant, int acting, int temporary, int frozen, int excess) {}

    public record HistoryRow(Long designationId, Long gradeId, Long unitId, String designation, String grade, String unit, int previous, int approved,
            LocalDate from, LocalDate lastDay, boolean replacedSameDay, String sourceNo, String approvingAuthority, String referenceNo,
            String exceptionReason, String approvedBy) {}

    private static class Tally {
        int approved, filled, vacant, acting, temporary, frozen, excess;
    }

    public List<Row> report(LocalDate date, GroupBy groupBy) {
        StructureState s = structure.on(date);
        StructureNames.Lookup names = structureNames.load();
        Map<Long, CadreLine> lineById = lines.findAll().stream().collect(Collectors.toMap(CadreLine::getId, l -> l));
        Map<Long, List<PostOccupancy>> byPost = occupancies.findInForce(date).stream().collect(Collectors.groupingBy(PostOccupancy::getPostId));

        Map<CadreLedger.Line, Tally> tallies = new HashMap<>();
        for (CadreVersion v : versions.findInForce(date)) {
            CadreLine l = lineById.get(v.getCadreLineId());
            tally(tallies, new CadreLedger.Line(l.getDesignationId(), l.getGradeId(), l.getUnitId())).approved += v.getApprovedCount();
        }
        for (StructureState.PostNode p : s.getPosts().values()) {
            if (p.getStatus() == PostStatus.ABOLISHED) continue;
            Tally t = tally(tallies, new CadreLedger.Line(p.getDesignationId(), p.getGradeId(), p.getUnitId()));
            switch (Coverage.of(p.getStatus(), byPost.getOrDefault(p.getId(), List.of()))) {
                case PERMANENT -> t.filled++;
                case ACTING -> t.acting++;
                case TEMPORARY -> t.temporary++;
                case FROZEN -> t.frozen++;
                default -> { }
            }
        }
        // Excess and vacancies are worked out per line, so a surplus in one unit never hides a vacancy in another.
        tallies.values().forEach(t -> {
            t.vacant = Math.max(0, t.approved - t.filled);
            t.excess = Math.max(0, t.filled - t.approved);
        });
        tallies.values().removeIf(t -> t.approved + t.filled + t.frozen == 0);

        Long divisionType = unitTypes.findAll().stream().filter(t -> t.getCode().equals("DIVISION")).map(OrgUnitType::getId).findFirst().orElse(-1L);
        Function<CadreLedger.Line, CadreLedger.Line> key = l -> switch (groupBy) {
            case LINE -> l;
            case DESIGNATION -> new CadreLedger.Line(l.designationId(), null, null);
            case GRADE -> new CadreLedger.Line(null, l.gradeId(), null);
            case UNIT -> new CadreLedger.Line(null, null, l.unitId());
            case DIVISION -> {
                Long division = s.ancestorOfType(l.unitId(), divisionType);
                yield new CadreLedger.Line(null, null, division == null ? l.unitId() : division);
            }
        };
        Map<CadreLedger.Line, Tally> grouped = new HashMap<>();
        tallies.forEach((l, t) -> {
            Tally g = tally(grouped, key.apply(l));
            g.approved += t.approved;
            g.filled += t.filled;
            g.vacant += t.vacant;
            g.acting += t.acting;
            g.temporary += t.temporary;
            g.frozen += t.frozen;
            g.excess += t.excess;
        });
        Comparator<String> text = Comparator.nullsFirst(Comparator.naturalOrder());
        return grouped.entrySet().stream().map(e -> {
            CadreLedger.Line l = e.getKey();
            Tally t = e.getValue();
            return new Row(l.designationId(), l.gradeId(), l.unitId(), l.designationId() == null ? null : names.designations().get(l.designationId()),
                    l.gradeId() == null ? null : names.grades().get(l.gradeId()), l.unitId() == null ? null : unitName(s, names, l.unitId()),
                    t.approved, t.filled, t.vacant, t.acting, t.temporary, t.frozen, t.excess);
        }).sorted(Comparator.comparing(Row::unit, text).thenComparing(Row::designation, text).thenComparing(Row::grade, text)).toList();
    }

    private static String unitName(StructureState s, StructureNames.Lookup names, Long id) {
        StructureState.UnitNode n = s.getUnits().get(id);
        return n == null ? names.unit(id) : n.getData().nameEn();
    }

    private static Tally tally(Map<CadreLedger.Line, Tally> map, CadreLedger.Line line) {
        return map.computeIfAbsent(line, l -> new Tally());
    }

    public List<HistoryRow> history(Long designationId, Long unitId) {
        StructureNames.Lookup names = structureNames.load();
        Map<Long, CadreLine> lineById = lines.findAll().stream().collect(Collectors.toMap(CadreLine::getId, l -> l));
        return versions.findAllByOrderByEffectiveFromDescIdDesc().stream().filter(v -> {
            CadreLine l = lineById.get(v.getCadreLineId());
            return (designationId == null || designationId.equals(l.getDesignationId())) && (unitId == null || unitId.equals(l.getUnitId()));
        }).map(v -> {
            CadreLine l = lineById.get(v.getCadreLineId());
            return new HistoryRow(l.getDesignationId(), l.getGradeId(), l.getUnitId(), names.designations().get(l.getDesignationId()),
                    names.grades().get(l.getGradeId()), names.unit(l.getUnitId()), v.getPreviousCount(), v.getApprovedCount(), v.getEffectiveFrom(),
                    v.lastDay(), v.superseded(), v.getSourceNo(), v.getApprovingAuthority(), v.getReferenceNo(), v.getExceptionReason(), v.getCreatedBy());
        }).toList();
    }
}
