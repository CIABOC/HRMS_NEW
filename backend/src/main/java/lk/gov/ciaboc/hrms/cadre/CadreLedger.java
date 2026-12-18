package lk.gov.ciaboc.hrms.cadre;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The approved numbers and the posts that stand behind them. Figures are the latest recorded ones, including changes
 * scheduled for the future; the report service answers "as of" questions.
 */
@Component
@RequiredArgsConstructor
public class CadreLedger {

    private final CadreLineRepository lines;
    private final CadreVersionRepository versions;
    private final PostVersionRepository postVersions;
    private final PostOccupancyRepository occupancies;

    public record Line(Long designationId, Long gradeId, Long unitId) {}

    public record Source(String no, String authority, String referenceNo, String exceptionReason) {}

    public Optional<CadreVersion> latest(Line l) {
        return lines.findByDesignationIdAndGradeIdAndUnitId(l.designationId(), l.gradeId(), l.unitId())
                .flatMap(c -> versions.findByCadreLineIdAndEffectiveToIsNull(c.getId()));
    }

    public int approved(Line l) {
        return latest(l).map(CadreVersion::getApprovedCount).orElse(0);
    }

    public int approved(Long designationId, Long gradeId, Long unitId) {
        return approved(new Line(designationId, gradeId, unitId));
    }

    /** Records a new approved number from a date. The previous number keeps its own row and dates. */
    public void set(Line l, int count, LocalDate from, Source source) {
        CadreLine line = lines.findByDesignationIdAndGradeIdAndUnitId(l.designationId(), l.gradeId(), l.unitId()).orElseGet(() -> {
            CadreLine c = new CadreLine();
            c.setDesignationId(l.designationId());
            c.setGradeId(l.gradeId());
            c.setUnitId(l.unitId());
            return lines.save(c);
        });
        Optional<CadreVersion> open = versions.findByCadreLineIdAndEffectiveToIsNull(line.getId());
        open.ifPresent(v -> v.supersedeFrom(from, "This cadre"));
        CadreVersion v = new CadreVersion();
        v.setCadreLineId(line.getId());
        v.setApprovedCount(count);
        v.setPreviousCount(open.map(CadreVersion::getApprovedCount).orElse(0));
        v.setEffectiveFrom(from);
        v.setSourceNo(source.no());
        v.setApprovingAuthority(source.authority());
        v.setReferenceNo(source.referenceNo());
        v.setExceptionReason(source.exceptionReason());
        v.setCreatedBy(CurrentUser.name());
        versions.save(v);
    }

    public List<PostVersion> posts(Line l) {
        return postVersions.findLatestInLine(l.designationId(), l.gradeId(), l.unitId());
    }

    public List<PostVersion> activePosts(Line l) {
        return posts(l).stream().filter(v -> v.getStatus() == PostStatus.ACTIVE).toList();
    }

    /** Posts with a permanent holder on the date or at any later time already recorded. */
    public long filledFrom(Line l, LocalDate date) {
        List<Long> ids = activePosts(l).stream().map(PostVersion::getPostId).toList();
        if (ids.isEmpty()) return 0;
        return occupancies.findReaching(ids, date).stream().filter(o -> o.getBasis() == Basis.PERMANENT).map(PostOccupancy::getPostId)
                .distinct().count();
    }

    /** The date of the latest recorded change to the line, if it is after the given date. */
    public Optional<String> laterChange(Line l, LocalDate date) {
        return latest(l).map(EffectiveDated::getEffectiveFrom).filter(d -> d.isAfter(date)).map(d -> d.format(EffectiveDated.DISPLAY));
    }
}
