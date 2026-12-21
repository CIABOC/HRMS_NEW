package lk.gov.ciaboc.hrms.performance;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Everything officers configure without code changes: the KPI library, criteria, KPI sets, the versioned scoring
 * rules, appraisal periods and institutional and divisional objectives (SRS 3.17).
 */
@Service
@RequiredArgsConstructor
public class PerformanceSetupService {

    private final KpiRepository kpis;
    private final CriterionRepository criteria;
    private final KpiSetRepository sets;
    private final PolicyVersionRepository policies;
    private final PeriodRepository periods;
    private final ObjectiveRepository objectives;
    private final AppraisalRepository appraisals;
    private final AuditService audit;
    private final Clock clock;

    // ---- KPI library -----------------------------------------------------------------------------------------------------

    public record KpiInput(String code, String name, String description, String jobFamily, Scoring.Measure measure, Scoring.Direction direction,
            String unitLabel, Double defaultTarget, Double cap, boolean active) {}

    @Transactional(readOnly = true)
    public List<Kpi> kpis() {
        return kpis.findAll(Sort.by("jobFamily", "name"));
    }

    @Transactional
    public Kpi saveKpi(Long id, KpiInput in) {
        Kpi k;
        if (id == null) {
            String code = code(in.code());
            if (kpis.existsByCodeIgnoreCase(code)) throw new BusinessException("The KPI code " + code + " is already in use.");
            k = new Kpi();
            k.setCode(code);
        } else {
            k = kpis.findById(id).orElseThrow(() -> new NotFoundException("KPI", id));
        }
        Map<String, Object> before = id == null ? null : kpiMap(k);
        k.setName(text(in.name(), 250, "Enter the name of the KPI."));
        k.setDescription(opt(in.description(), 2000));
        k.setJobFamily(opt(in.jobFamily(), 80));
        if (in.measure() == null || in.direction() == null) throw new BusinessException("Choose how the KPI is measured and whether higher or lower is better.");
        k.setMeasure(in.measure());
        k.setDirection(in.direction());
        k.setUnitLabel(opt(in.unitLabel(), 40));
        if (in.defaultTarget() != null && in.defaultTarget() <= 0) throw new BusinessException("The default target must be more than 0.");
        k.setDefaultTarget(in.defaultTarget());
        if (in.cap() != null && (in.cap() < 100 || in.cap() > 200)) throw new BusinessException("A score cap must be between 100 and 200.");
        k.setCap(in.cap());
        k.setActive(in.active());
        k.setUpdatedBy(CurrentUser.name());
        k.setUpdatedAt(Instant.now());
        kpis.saveAndFlush(k);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", before);
        details.put("after", kpiMap(k));
        audit.record(id == null ? "CREATE" : "UPDATE", "KPI", k.getId(), (id == null ? "Added KPI " : "Changed KPI ") + k.getName(), null, details);
        return k;
    }

    private static Map<String, Object> kpiMap(Kpi k) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", k.getName());
        m.put("measure", k.getMeasure());
        m.put("direction", k.getDirection());
        m.put("unit", k.getUnitLabel());
        m.put("defaultTarget", k.getDefaultTarget());
        m.put("cap", k.getCap());
        m.put("active", k.isActive());
        return m;
    }

    // ---- criteria --------------------------------------------------------------------------------------------------------

    public record CriterionInput(String code, String name, String description, Criterion.Component component, boolean active) {}

    @Transactional(readOnly = true)
    public List<Criterion> criteria() {
        return criteria.findAll(Sort.by("component", "name"));
    }

    @Transactional
    public Criterion saveCriterion(Long id, CriterionInput in) {
        Criterion c;
        if (id == null) {
            String code = code(in.code());
            if (criteria.existsByCodeIgnoreCase(code)) throw new BusinessException("The criterion code " + code + " is already in use.");
            c = new Criterion();
            c.setCode(code);
            if (in.component() == null) throw new BusinessException("Choose whether it rates behaviour or development.");
            c.setComponent(in.component());
        } else {
            c = criteria.findById(id).orElseThrow(() -> new NotFoundException("Criterion", id));
            if (in.component() != null && in.component() != c.getComponent()) {
                throw new BusinessException("The component of a criterion cannot change. Add a new criterion instead.");
            }
        }
        c.setName(text(in.name(), 250, "Enter the name of the criterion."));
        c.setDescription(opt(in.description(), 2000));
        c.setActive(in.active());
        c.setUpdatedBy(CurrentUser.name());
        c.setUpdatedAt(Instant.now());
        criteria.saveAndFlush(c);
        audit.record(id == null ? "CREATE" : "UPDATE", "Performance criterion", c.getId(), (id == null ? "Added " : "Changed ") + "criterion " + c.getName());
        return c;
    }

    // ---- KPI sets --------------------------------------------------------------------------------------------------------

    public record SetItemInput(Long kpiId, Long criterionId, double weight, Double target) {}

    public record SetInput(String name, String jobFamily, Long designationId, boolean active, List<SetItemInput> items) {}

    @Transactional(readOnly = true)
    public List<KpiSet> sets() {
        return sets.findAll(Sort.by("name"));
    }

    @Transactional
    public KpiSet saveSet(Long id, SetInput in) {
        KpiSet s = id == null ? new KpiSet() : sets.findById(id).orElseThrow(() -> new NotFoundException("KPI set", id));
        String name = text(in.name(), 200, "Enter the name of the KPI set.");
        if ((id == null || !name.equalsIgnoreCase(s.getName())) && sets.existsByNameIgnoreCase(name)) {
            throw new BusinessException("A KPI set called " + name + " already exists.");
        }
        s.setName(name);
        s.setJobFamily(opt(in.jobFamily(), 80));
        s.setDesignationId(in.designationId());
        s.setActive(in.active());
        List<SetItemInput> items = in.items() == null ? List.of() : in.items();
        double kpiWeight = 0;
        Map<Criterion.Component, Double> ratingWeight = new EnumMap<>(Criterion.Component.class);
        s.getItems().clear();
        int order = 0;
        Set<String> seen = new HashSet<>();
        for (SetItemInput i : items) {
            if ((i.kpiId() == null) == (i.criterionId() == null)) throw new BusinessException("Each item is either a KPI or a criterion.");
            if (i.weight() <= 0 || i.weight() > 100) throw new BusinessException("Each weight must be more than 0 and at most 100.");
            if (!seen.add(i.kpiId() != null ? "k" + i.kpiId() : "c" + i.criterionId())) throw new BusinessException("An item appears twice in the set.");
            KpiSetItem item = new KpiSetItem();
            if (i.kpiId() != null) {
                Kpi k = kpis.findById(i.kpiId()).orElseThrow(() -> new NotFoundException("KPI", i.kpiId()));
                if (i.target() != null && i.target() <= 0) throw new BusinessException("The target of " + k.getName() + " must be more than 0.");
                item.setKpiId(k.getId());
                item.setTarget(i.target());
                kpiWeight += i.weight();
            } else {
                Criterion c = criteria.findById(i.criterionId()).orElseThrow(() -> new NotFoundException("Criterion", i.criterionId()));
                item.setCriterionId(c.getId());
                ratingWeight.merge(c.getComponent(), i.weight(), Double::sum);
            }
            item.setWeight(i.weight());
            item.setSortOrder(++order);
            s.getItems().add(item);
        }
        if (kpiWeight > 0 && Math.abs(kpiWeight - 100) > 0.001) throw new BusinessException("The KPI weights add up to " + fmt(kpiWeight) + ". They must total 100.");
        ratingWeight.forEach((c, w) -> {
            if (Math.abs(w - 100) > 0.001) throw new BusinessException("The " + c.name().toLowerCase() + " criteria weights add up to " + fmt(w) + ". They must total 100.");
        });
        s.setUpdatedBy(CurrentUser.name());
        s.setUpdatedAt(Instant.now());
        sets.saveAndFlush(s);
        audit.record(id == null ? "CREATE" : "UPDATE", "KPI set", s.getId(), (id == null ? "Added" : "Changed") + " KPI set " + s.getName());
        return s;
    }

    // ---- scoring rules ---------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<PolicyVersion> policies() {
        return policies.findAllByOrderByVersionNoDesc();
    }

    /** The published version in force on the date. */
    @Transactional(readOnly = true)
    public PolicyVersion policyOn(LocalDate date) {
        return policies.findAllByOrderByVersionNoDesc().stream()
                .filter(p -> p.getStatus() == PolicyVersion.Status.PUBLISHED && !p.getEffectiveFrom().isAfter(date))
                .max(Comparator.comparing(PolicyVersion::getEffectiveFrom).thenComparing(PolicyVersion::getVersionNo))
                .orElseThrow(() -> new BusinessException("No scoring rules are in force on " + date.format(EffectiveDated.DISPLAY) + ". Publish a version first."));
    }

    public PolicyVersion policy(Long id) {
        return policies.findById(id).orElseThrow(() -> new NotFoundException("Scoring rules version", id));
    }

    /** Starts a draft from the latest version, or saves the draft. Only one draft exists at a time. */
    @Transactional
    public PolicyVersion saveDraft(PolicyConfig config, String note) {
        if (config == null) throw new BusinessException("Enter the scoring rules.");
        List<String> problems = config.problems();
        if (!problems.isEmpty()) throw new BusinessException(problems);
        PolicyVersion draft = policies.findByStatus(PolicyVersion.Status.DRAFT).orElseGet(() -> {
            PolicyVersion d = new PolicyVersion();
            d.setVersionNo(policies.findAllByOrderByVersionNoDesc().stream().findFirst().map(PolicyVersion::getVersionNo).orElse(0) + 1);
            d.setStatus(PolicyVersion.Status.DRAFT);
            d.setCreatedBy(CurrentUser.name());
            return d;
        });
        draft.setConfig(config);
        draft.setNote(opt(note, 2000));
        policies.saveAndFlush(draft);
        audit.record("UPDATE", "Performance rules", draft.getId(), "Saved draft scoring rules version " + draft.getVersionNo(), note, null);
        return draft;
    }

    @Transactional
    public void discardDraft() {
        policies.findByStatus(PolicyVersion.Status.DRAFT).ifPresent(d -> {
            policies.delete(d);
            audit.record("DELETE", "Performance rules", d.getId(), "Discarded draft scoring rules version " + d.getVersionNo());
        });
    }

    /** Publishes the draft. Periods already started keep the version they were given (configurability with history). */
    @Transactional
    public PolicyVersion publish(LocalDate effectiveFrom, String note) {
        PolicyVersion d = policies.findByStatus(PolicyVersion.Status.DRAFT).orElseThrow(() -> new BusinessException("There is no draft to publish."));
        if (effectiveFrom == null) throw new BusinessException("Enter the date from which the rules apply.");
        if (opt(note, 2000) == null) throw new BusinessException("Enter the approval reference or the reason for the change.");
        List<String> problems = d.getConfig().problems();
        if (!problems.isEmpty()) throw new BusinessException(problems);
        d.setStatus(PolicyVersion.Status.PUBLISHED);
        d.setEffectiveFrom(effectiveFrom);
        d.setNote(note.trim());
        d.setPublishedBy(CurrentUser.name());
        d.setPublishedAt(Instant.now());
        audit.record("PUBLISH", "Performance rules", d.getId(), "Published scoring rules version " + d.getVersionNo() + ", in force from "
                + effectiveFrom.format(EffectiveDated.DISPLAY), note.trim(), Map.of("config", d.getConfig()));
        return d;
    }

    // ---- periods and objectives ------------------------------------------------------------------------------------------

    public record PeriodInput(String code, String name, LocalDate startDate, LocalDate endDate, Long policyVersionId) {}

    @Transactional(readOnly = true)
    public List<Period> periods() {
        return periods.findAllByOrderByStartDateDesc();
    }

    public Period period(Long id) {
        return periods.findById(id).orElseThrow(() -> new NotFoundException("Appraisal period", id));
    }

    @Transactional
    public Period savePeriod(Long id, PeriodInput in) {
        Period p;
        if (id == null) {
            String code = code(in.code());
            if (periods.existsByCodeIgnoreCase(code)) throw new BusinessException("The period code " + code + " is already in use.");
            p = new Period();
            p.setCode(code);
            p.setStatus(Period.Status.PLANNING);
            p.setCreatedBy(CurrentUser.name());
        } else {
            p = period(id);
            if (p.getStatus() == Period.Status.CLOSED) throw new BusinessException(p.getName() + " is closed.");
        }
        if (in.startDate() == null || in.endDate() == null || !in.endDate().isAfter(in.startDate())) {
            throw new BusinessException("Enter a start date and an end date after it.");
        }
        p.setName(text(in.name(), 160, "Enter the name of the period."));
        boolean hasAppraisals = id != null && !appraisals.findByPeriodId(id).isEmpty();
        Long policyId = in.policyVersionId() != null ? in.policyVersionId() : policyOn(in.startDate()).getId();
        PolicyVersion policy = policy(policyId);
        if (policy.getStatus() != PolicyVersion.Status.PUBLISHED) throw new BusinessException("Choose published scoring rules.");
        if (hasAppraisals && !policyId.equals(p.getPolicyVersionId())) {
            throw new BusinessException("Appraisals already use the scoring rules of this period, so they cannot be changed.");
        }
        p.setStartDate(in.startDate());
        p.setEndDate(in.endDate());
        p.setPolicyVersionId(policyId);
        periods.saveAndFlush(p);
        audit.record(id == null ? "CREATE" : "UPDATE", "Appraisal period", p.getId(), (id == null ? "Added" : "Changed") + " appraisal period " + p.getName());
        return p;
    }

    @Transactional
    public Period setPeriodStatus(Long id, Period.Status status) {
        Period p = period(id);
        if (p.getStatus() == Period.Status.CLOSED) throw new BusinessException(p.getName() + " is already closed.");
        if (status == Period.Status.PLANNING) throw new BusinessException("A period cannot go back to planning.");
        if (status == Period.Status.CLOSED && appraisals.findByPeriodId(id).stream().anyMatch(a -> a.getStatus() != Appraisal.Status.FINAL)) {
            throw new BusinessException("Some appraisals of " + p.getName() + " are not final yet.");
        }
        Period.Status before = p.getStatus();
        p.setStatus(status);
        audit.record("UPDATE", "Appraisal period", id, p.getName() + ": " + before.name().toLowerCase() + " to " + status.name().toLowerCase());
        return p;
    }

    public record ObjectiveInput(Long unitId, Long parentId, String title, String description, int sortOrder) {}

    @Transactional(readOnly = true)
    public List<Objective> objectives(Long periodId) {
        return objectives.findByPeriodIdOrderBySortOrderAscIdAsc(periodId);
    }

    @Transactional
    public Objective saveObjective(Long periodId, Long id, ObjectiveInput in) {
        Period p = period(periodId);
        if (p.getStatus() == Period.Status.CLOSED) throw new BusinessException(p.getName() + " is closed.");
        Objective o = id == null ? new Objective() : objectives.findById(id).filter(x -> x.getPeriodId().equals(periodId))
                .orElseThrow(() -> new NotFoundException("Objective", id));
        if (in.parentId() != null) {
            Objective parent = objectives.findById(in.parentId()).filter(x -> x.getPeriodId().equals(periodId))
                    .orElseThrow(() -> new BusinessException("Choose an institutional objective of the same period."));
            if (parent.getUnitId() != null) throw new BusinessException("A divisional objective can only sit under an institutional objective.");
            if (in.unitId() == null) throw new BusinessException("Choose the division of an objective that supports an institutional one.");
        }
        if (id != null && in.unitId() != null && objectives(periodId).stream().anyMatch(x -> id.equals(x.getParentId()))) {
            throw new BusinessException("Divisional objectives support this one, so it must stay institutional.");
        }
        o.setPeriodId(periodId);
        o.setUnitId(in.unitId());
        o.setParentId(in.parentId());
        o.setTitle(text(in.title(), 300, "Enter the objective."));
        o.setDescription(opt(in.description(), 4000));
        o.setSortOrder(in.sortOrder());
        if (o.getCreatedBy() == null) o.setCreatedBy(CurrentUser.name());
        objectives.saveAndFlush(o);
        audit.record(id == null ? "CREATE" : "UPDATE", "Performance objective", o.getId(), (id == null ? "Added" : "Changed") + " objective " + o.getTitle());
        return o;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    static String code(String c) {
        String code = c == null ? "" : c.strip().toUpperCase();
        if (!code.matches("[A-Z0-9_.\\-/]{1,40}")) throw new BusinessException("Enter a code of up to 40 letters, digits or _ . - / characters.");
        return code;
    }

    static String text(String s, int max, String message) {
        if (s == null || s.isBlank()) throw new BusinessException(message);
        if (s.strip().length() > max) throw new BusinessException("Keep it to " + max + " characters.");
        return s.strip();
    }

    static String opt(String s, int max) {
        if (s == null || s.isBlank()) return null;
        if (s.strip().length() > max) throw new BusinessException("Keep text to " + max + " characters.");
        return s.strip();
    }

    static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.2f", d);
    }
}
