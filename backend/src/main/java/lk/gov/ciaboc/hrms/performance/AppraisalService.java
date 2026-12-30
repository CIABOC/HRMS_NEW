package lk.gov.ciaboc.hrms.performance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.establishment.Employee;
import lk.gov.ciaboc.hrms.establishment.EmployeeRepository;
import lk.gov.ciaboc.hrms.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The appraisal of one employee for one period (SRS 3.17, UMDPMM v1.1):
 * planning and agreement of goals, self-evaluation, supervisor evaluation, review and approval by a second officer,
 * acknowledgement or appeal. The system calculates; people decide at every step.
 */
@Service
@RequiredArgsConstructor
public class AppraisalService {

    /** The parts the current user plays in an appraisal. HR acts for an employee who has no user account. */
    public enum Part { EMPLOYEE, SUPERVISOR, REVIEWER, HR, DECIDER }

    private final AppraisalRepository appraisals;
    private final PeriodRepository periods;
    private final KpiRepository kpis;
    private final CriterionRepository criteria;
    private final KpiSetRepository sets;
    private final ObjectiveRepository objectives;
    private final EventRepository events;
    private final EmployeeRepository employees;
    private final AppUserRepository users;
    private final AttachmentService attachmentService;
    private final AttachmentRepository attachments;
    private final PerformanceSetupService setup;
    private final AccessScope scope;
    private final AuditService audit;

    private static final String ENTITY = "Appraisal";

    // ---- who may do what -------------------------------------------------------------------------------------------------

    public Set<Part> parts(Appraisal a) {
        String me = CurrentUser.name();
        Set<Part> out = EnumSet.noneOf(Part.class);
        Optional<AppUser> account = users.findByEmployeeId(a.getEmployeeId());
        if (account.isPresent() && account.get().getUsername().equalsIgnoreCase(me)) out.add(Part.EMPLOYEE);
        if (a.getSupervisor().equalsIgnoreCase(me)) out.add(Part.SUPERVISOR);
        if (a.getReviewer().equalsIgnoreCase(me)) out.add(Part.REVIEWER);
        Set<Long> units = scope.unitsOfEmployees().getOrDefault(a.getEmployeeId(), Set.of());
        if (covers(Permission.PERFORMANCE_MANAGE, units)) out.add(Part.HR);
        if (covers(Permission.PERFORMANCE_DECIDE, units)) out.add(Part.DECIDER);
        return out;
    }

    private boolean covers(Permission p, Set<Long> units) {
        Set<Long> mine = scope.units(p);
        return mine == null || units.stream().anyMatch(mine::contains);
    }

    /** The employee, or HR on behalf of an employee who has no user account. */
    private boolean actsAsEmployee(Appraisal a, Set<Part> parts) {
        return parts.contains(Part.EMPLOYEE) || (parts.contains(Part.HR) && users.findByEmployeeId(a.getEmployeeId()).isEmpty()
                && !parts.contains(Part.SUPERVISOR) && !parts.contains(Part.REVIEWER));
    }

    public List<String> actions(Appraisal a, Set<Part> parts) {
        List<String> out = new ArrayList<>();
        boolean employee = actsAsEmployee(a, parts);
        boolean supervisor = parts.contains(Part.SUPERVISOR);
        boolean reviewer = parts.contains(Part.REVIEWER);
        boolean hr = parts.contains(Part.HR);
        switch (a.getStatus()) {
            case PLANNING -> {
                if (employee || supervisor || hr) out.add("plan");
                if (employee && !a.isEmployeeAgreed()) out.add("agree");
                if (supervisor && !a.isSupervisorAgreed()) out.add("agree");
                if (hr) out.add("delete");
            }
            case IN_PROGRESS -> {
                if (employee) out.addAll(List.of("self", "submit-self", "evidence"));
                if (supervisor) out.addAll(List.of("propose-demerit", "evidence"));
            }
            case SUPERVISOR_REVIEW -> {
                if (supervisor) out.addAll(List.of("evaluate", "return-to-employee", "submit-review", "propose-demerit", "evidence"));
                if (employee) out.add("evidence");
            }
            case REVIEW -> {
                if (reviewer) out.addAll(List.of("approve", "return-to-supervisor", "decide-demerit"));
            }
            case APPROVED -> {
                if (employee) out.addAll(List.of("acknowledge", "appeal"));
            }
            case APPEALED -> {
                if (parts.contains(Part.DECIDER) && !supervisor && !reviewer && !parts.contains(Part.EMPLOYEE)) out.add("decide-appeal");
            }
            case FINAL -> { }
        }
        if (employee && a.getDemerits().stream().anyMatch(d -> d.getStatus() == Demerit.Status.PROPOSED)
                && a.getStatus() != Appraisal.Status.APPROVED && a.getStatus() != Appraisal.Status.FINAL) {
            out.add("respond-demerit");
        }
        if (hr && a.getStatus() != Appraisal.Status.FINAL && a.getStatus() != Appraisal.Status.APPROVED) out.add("people");
        return out.stream().distinct().toList();
    }

    private Appraisal find(Long id) {
        return appraisals.findById(id).orElseThrow(() -> new NotFoundException("Appraisal", id));
    }

    /** The appraisal, if the current user takes part in it or is responsible for it. */
    public Appraisal visible(Long id) {
        Appraisal a = find(id);
        if (parts(a).isEmpty()) throw new OutOfScopeException("This appraisal is not one of yours or of the units you are responsible for.");
        return a;
    }

    private Appraisal allowed(Long id, String action) {
        Appraisal a = find(id);
        Set<Part> parts = parts(a);
        if (parts.isEmpty()) throw new OutOfScopeException("This appraisal is not one of yours or of the units you are responsible for.");
        if (!actions(a, parts).contains(action)) {
            throw new BusinessException("You cannot do this now. The appraisal is " + label(a.getStatus()) + ".");
        }
        return a;
    }

    static String label(Appraisal.Status s) {
        return switch (s) {
            case PLANNING -> "being planned";
            case IN_PROGRESS -> "in progress";
            case SUPERVISOR_REVIEW -> "with the supervisor";
            case REVIEW -> "with the reviewing officer";
            case APPROVED -> "approved and waiting for the employee";
            case APPEALED -> "under appeal";
            case FINAL -> "final";
        };
    }

    // ---- listing ---------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Appraisal> list(Long periodId) {
        List<Appraisal> all = periodId == null ? appraisals.findAll() : appraisals.findByPeriodId(periodId);
        return all.stream().filter(a -> !parts(a).isEmpty()).sorted(Comparator.comparing(Appraisal::getId).reversed()).toList();
    }

    // ---- opening an appraisal --------------------------------------------------------------------------------------------

    public record CreateInput(Long periodId, Long employeeId, String supervisor, String reviewer, Long kpiSetId) {}

    @Transactional
    public Appraisal create(CreateInput in) {
        Period p = setup.period(in.periodId() == null ? -1 : in.periodId());
        if (p.getStatus() == Period.Status.CLOSED) throw new BusinessException(p.getName() + " is closed.");
        Employee e = employees.findById(in.employeeId() == null ? -1 : in.employeeId()).orElseThrow(() -> new BusinessException("Choose the employee."));
        if (!e.isActive()) throw new BusinessException(e.getNameWithInitials() + " is not an active employee.");
        if (!covers(Permission.PERFORMANCE_MANAGE, scope.unitsOfEmployees().getOrDefault(e.getId(), Set.of()))) {
            throw new OutOfScopeException(e.getNameWithInitials() + " works outside the units you are responsible for.");
        }
        if (appraisals.existsByPeriodIdAndEmployeeId(p.getId(), e.getId())) {
            throw new BusinessException(e.getNameWithInitials() + " already has an appraisal for " + p.getName() + ".");
        }
        Appraisal a = new Appraisal();
        a.setPeriodId(p.getId());
        a.setEmployeeId(e.getId());
        a.setPolicyVersionId(p.getPolicyVersionId());
        a.setCreatedBy(CurrentUser.name());
        people(a, in.supervisor(), in.reviewer());
        if (in.kpiSetId() != null) applySet(a, in.kpiSetId());
        appraisals.saveAndFlush(a);
        event(a, "OPEN", null, a.getStatus(), null);
        audit.record("CREATE", ENTITY, a.getId(), "Opened the " + p.getName() + " appraisal of " + e.getEmployeeNo() + " " + e.getNameWithInitials());
        return a;
    }

    @Transactional
    public Appraisal changePeople(Long id, String supervisor, String reviewer, String reason) {
        Appraisal a = allowed(id, "people");
        if (PerformanceSetupService.opt(reason, 2000) == null) throw new BusinessException("Enter the reason for the change.");
        String before = a.getSupervisor() + " / " + a.getReviewer();
        people(a, supervisor, reviewer);
        event(a, "PEOPLE", a.getStatus(), a.getStatus(), "Supervisor / reviewer " + before + " to " + a.getSupervisor() + " / " + a.getReviewer() + ": " + reason.trim());
        audit.record("UPDATE", ENTITY, id, "Changed the supervisor or reviewing officer of appraisal " + id, reason.trim(), null);
        return a;
    }

    private void people(Appraisal a, String supervisor, String reviewer) {
        AppUser s = activeUser(supervisor, "supervisor");
        AppUser r = activeUser(reviewer, "reviewing officer");
        if (s.getId().equals(r.getId())) throw new BusinessException("The supervisor and the reviewing officer must be different people.");
        if (a.getEmployeeId().equals(s.getEmployeeId()) || a.getEmployeeId().equals(r.getEmployeeId())) {
            throw new BusinessException("Employees cannot supervise or review their own appraisal.");
        }
        a.setSupervisor(s.getUsername());
        a.setReviewer(r.getUsername());
    }

    private AppUser activeUser(String username, String what) {
        if (username == null || username.isBlank()) throw new BusinessException("Choose the " + what + ".");
        AppUser u = users.findByUsernameIgnoreCase(username.trim()).orElseThrow(() -> new BusinessException("There is no user " + username.trim() + "."));
        if (!u.isActive()) throw new BusinessException("The " + what + " " + u.getUsername() + " cannot sign in.");
        return u;
    }

    @Transactional
    public void delete(Long id, String reason) {
        Appraisal a = allowed(id, "delete");
        if (PerformanceSetupService.opt(reason, 2000) == null) throw new BusinessException("Enter the reason for deleting the appraisal.");
        events.findByAppraisalIdOrderByIdAsc(id).forEach(events::delete);
        appraisals.delete(a);
        audit.record("DELETE", ENTITY, id, "Deleted appraisal " + id + " while it was being planned", reason.trim(), null);
    }

    // ---- planning: goals, targets and weights ----------------------------------------------------------------------------

    public record LineInput(Long id, Long kpiId, Long objectiveId, String title, Scoring.Measure measure, Scoring.Direction direction,
            String unitLabel, Double target, Double weight, Double cap) {}

    public record RatingInput(Long id, Long criterionId, Double weight) {}

    public record PlanInput(List<LineInput> lines, List<RatingInput> ratings) {}

    /** Replaces the goals. Any change withdraws both agreements, so both sides agree to the same plan. */
    @Transactional
    public Appraisal plan(Long id, PlanInput in) {
        Appraisal a = allowed(id, "plan");
        Map<Long, Line> old = a.getLines().stream().collect(Collectors.toMap(Line::getId, l -> l));
        List<Line> lines = new ArrayList<>();
        int order = 0;
        Set<Long> objectiveIds = objectives.findByPeriodIdOrderBySortOrderAscIdAsc(a.getPeriodId()).stream().map(Objective::getId).collect(Collectors.toSet());
        for (LineInput i : in.lines() == null ? List.<LineInput>of() : in.lines()) {
            Line l = i.id() == null ? new Line() : Optional.ofNullable(old.get(i.id())).orElseThrow(() -> new NotFoundException("Responsibility", i.id()));
            if (i.kpiId() != null && !kpis.existsById(i.kpiId())) throw new NotFoundException("KPI", i.kpiId());
            if (i.objectiveId() != null && !objectiveIds.contains(i.objectiveId())) throw new BusinessException("Choose an objective of this period.");
            l.setKpiId(i.kpiId());
            l.setObjectiveId(i.objectiveId());
            l.setTitle(PerformanceSetupService.text(i.title(), 250, "Enter each responsibility."));
            if (i.measure() == null || i.direction() == null) throw new BusinessException("Choose how " + l.getTitle() + " is measured.");
            l.setMeasure(i.measure());
            l.setDirection(i.direction());
            l.setUnitLabel(PerformanceSetupService.opt(i.unitLabel(), 40));
            if (i.target() == null || i.target() <= 0) throw new BusinessException("The target of " + l.getTitle() + " must be more than 0.");
            if (i.weight() == null || i.weight() <= 0 || i.weight() > 100) throw new BusinessException("The weight of " + l.getTitle() + " must be more than 0 and at most 100.");
            if (i.cap() != null && (i.cap() < 100 || i.cap() > 200)) throw new BusinessException("A score cap must be between 100 and 200.");
            l.setTarget(i.target());
            l.setWeight(i.weight());
            l.setCap(i.cap());
            l.setSortOrder(++order);
            lines.add(l);
        }
        a.getLines().clear();
        a.getLines().addAll(lines);

        Map<Long, Rating> oldRatings = a.getRatings().stream().collect(Collectors.toMap(Rating::getId, r -> r));
        List<Rating> ratings = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (RatingInput i : in.ratings() == null ? List.<RatingInput>of() : in.ratings()) {
            Rating r = i.id() == null ? new Rating() : Optional.ofNullable(oldRatings.get(i.id())).orElseThrow(() -> new NotFoundException("Rating", i.id()));
            Criterion c = criteria.findById(i.criterionId() == null ? -1 : i.criterionId()).orElseThrow(() -> new BusinessException("Choose each criterion."));
            if (!seen.add(c.getId())) throw new BusinessException(c.getName() + " appears twice.");
            if (i.weight() == null || i.weight() <= 0 || i.weight() > 100) throw new BusinessException("The weight of " + c.getName() + " must be more than 0 and at most 100.");
            r.setCriterionId(c.getId());
            r.setName(c.getName());
            r.setComponent(c.getComponent());
            r.setWeight(i.weight());
            ratings.add(r);
        }
        a.getRatings().clear();
        a.getRatings().addAll(ratings);
        boolean wasAgreed = a.isEmployeeAgreed() || a.isSupervisorAgreed();
        a.setEmployeeAgreed(false);
        a.setSupervisorAgreed(false);
        appraisals.saveAndFlush(a);
        event(a, "PLAN", a.getStatus(), a.getStatus(), wasAgreed ? "Goals changed; agreements withdrawn" : "Goals saved");
        return a;
    }

    @Transactional
    public Appraisal applyKpiSet(Long id, Long setId) {
        Appraisal a = allowed(id, "plan");
        a.getLines().clear();
        a.getRatings().clear();
        appraisals.flush();
        applySet(a, setId);
        a.setEmployeeAgreed(false);
        a.setSupervisorAgreed(false);
        event(a, "PLAN", a.getStatus(), a.getStatus(), "Goals taken from KPI set " + sets.findById(setId).map(KpiSet::getName).orElse(""));
        return a;
    }

    private void applySet(Appraisal a, Long setId) {
        KpiSet s = sets.findById(setId).orElseThrow(() -> new NotFoundException("KPI set", setId));
        if (!s.isActive()) throw new BusinessException("The KPI set " + s.getName() + " is no longer in use.");
        int order = 0;
        for (KpiSetItem i : s.getItems()) {
            if (i.getKpiId() != null) {
                Kpi k = kpis.findById(i.getKpiId()).orElseThrow();
                Line l = new Line();
                l.setKpiId(k.getId());
                l.setTitle(k.getName());
                l.setMeasure(k.getMeasure());
                l.setDirection(k.getDirection());
                l.setUnitLabel(k.getUnitLabel());
                Double target = i.getTarget() != null ? i.getTarget() : k.getDefaultTarget();
                l.setTarget(target != null ? target : 100);
                l.setWeight(i.getWeight());
                l.setCap(k.getCap());
                l.setSortOrder(++order);
                a.getLines().add(l);
            } else {
                Criterion c = criteria.findById(i.getCriterionId()).orElseThrow();
                Rating r = new Rating();
                r.setCriterionId(c.getId());
                r.setName(c.getName());
                r.setComponent(c.getComponent());
                r.setWeight(i.getWeight());
                a.getRatings().add(r);
            }
        }
    }

    /** Problems that stop the goals from being agreed. */
    public List<String> planProblems(Appraisal a) {
        List<String> out = new ArrayList<>();
        if (a.getLines().isEmpty()) out.add("Add at least one responsibility with a target.");
        double w = a.getLines().stream().mapToDouble(Line::getWeight).sum();
        if (!a.getLines().isEmpty() && Math.abs(w - 100) > 0.001) out.add("The responsibility weights add up to " + PerformanceSetupService.fmt(w) + ". They must total 100.");
        for (Criterion.Component c : Criterion.Component.values()) {
            List<Rating> list = a.getRatings().stream().filter(r -> r.getComponent() == c).toList();
            double rw = list.stream().mapToDouble(Rating::getWeight).sum();
            if (!list.isEmpty() && Math.abs(rw - 100) > 0.001) {
                out.add("The " + c.name().toLowerCase() + " criteria weights add up to " + PerformanceSetupService.fmt(rw) + ". They must total 100.");
            }
        }
        return out;
    }

    /** The employee and the supervisor each agree the goals. When both have, the appraisal is in progress. */
    @Transactional
    public Appraisal agree(Long id) {
        Appraisal a = allowed(id, "agree");
        List<String> problems = planProblems(a);
        if (!problems.isEmpty()) throw new BusinessException(problems);
        Set<Part> parts = parts(a);
        if (parts.contains(Part.SUPERVISOR) && !a.isSupervisorAgreed()) a.setSupervisorAgreed(true);
        else a.setEmployeeAgreed(true);
        Appraisal.Status before = a.getStatus();
        if (a.isEmployeeAgreed() && a.isSupervisorAgreed()) a.setStatus(Appraisal.Status.IN_PROGRESS);
        event(a, "AGREE", before, a.getStatus(), parts.contains(Part.SUPERVISOR) ? "Supervisor agreed the goals" : "Employee agreed the goals");
        return a;
    }

    // ---- self and supervisor evaluation ----------------------------------------------------------------------------------

    public record SelfLine(Long id, Double selfActual, String selfNote) {}

    public record SelfRating(Long id, Double selfScore) {}

    public record SelfInput(List<SelfLine> lines, List<SelfRating> ratings, String comment) {}

    @Transactional
    public Appraisal saveSelf(Long id, SelfInput in) {
        Appraisal a = allowed(id, "self");
        Map<Long, Line> lines = byId(a.getLines(), Line::getId);
        for (SelfLine s : in.lines() == null ? List.<SelfLine>of() : in.lines()) {
            Line l = get(lines, s.id(), "Responsibility");
            if (s.selfActual() != null && s.selfActual() < 0) throw new BusinessException("An achievement cannot be negative.");
            l.setSelfActual(s.selfActual());
            l.setSelfNote(PerformanceSetupService.opt(s.selfNote(), 4000));
        }
        Map<Long, Rating> ratings = byId(a.getRatings(), Rating::getId);
        for (SelfRating s : in.ratings() == null ? List.<SelfRating>of() : in.ratings()) {
            get(ratings, s.id(), "Rating").setSelfScore(score(s.selfScore()));
        }
        a.setEmployeeComment(PerformanceSetupService.opt(in.comment(), 4000));
        return a;
    }

    @Transactional
    public Appraisal submitSelf(Long id) {
        Appraisal a = allowed(id, "submit-self");
        List<String> missing = new ArrayList<>();
        a.getLines().stream().filter(l -> l.getSelfActual() == null).forEach(l -> missing.add("Enter your achievement for " + l.getTitle() + "."));
        a.getRatings().stream().filter(r -> r.getSelfScore() == null).forEach(r -> missing.add("Rate yourself on " + r.getName() + "."));
        if (!missing.isEmpty()) throw new BusinessException(missing);
        return move(a, Appraisal.Status.SUPERVISOR_REVIEW, "SUBMIT_SELF", null);
    }

    public record EvalLine(Long id, Double actual, String supervisorNote, String excludedReason) {}

    public record EvalRating(Long id, Double score, String note) {}

    public record EvalInput(List<EvalLine> lines, List<EvalRating> ratings, String comment) {}

    /** The supervisor verifies each achievement. An approved exception (such as long leave) excludes a line with a reason. */
    @Transactional
    public Appraisal evaluate(Long id, EvalInput in) {
        Appraisal a = allowed(id, "evaluate");
        Map<Long, Line> lines = byId(a.getLines(), Line::getId);
        for (EvalLine e : in.lines() == null ? List.<EvalLine>of() : in.lines()) {
            Line l = get(lines, e.id(), "Responsibility");
            if (e.actual() != null && e.actual() < 0) throw new BusinessException("An achievement cannot be negative.");
            l.setActual(e.actual());
            l.setSupervisorNote(PerformanceSetupService.opt(e.supervisorNote(), 4000));
            l.setExcludedReason(PerformanceSetupService.opt(e.excludedReason(), 2000));
        }
        if (!a.getLines().isEmpty() && a.getLines().stream().allMatch(l -> l.getExcludedReason() != null)) {
            throw new BusinessException("At least one responsibility must be assessed.");
        }
        Map<Long, Rating> ratings = byId(a.getRatings(), Rating::getId);
        for (EvalRating e : in.ratings() == null ? List.<EvalRating>of() : in.ratings()) {
            Rating r = get(ratings, e.id(), "Rating");
            r.setScore(score(e.score()));
            r.setNote(PerformanceSetupService.opt(e.note(), 4000));
        }
        a.setSupervisorComment(PerformanceSetupService.opt(in.comment(), 4000));
        return a;
    }

    @Transactional
    public Appraisal returnToEmployee(Long id, String remarks) {
        return move(allowed(id, "return-to-employee"), Appraisal.Status.IN_PROGRESS, "RETURN", required(remarks));
    }

    @Transactional
    public Appraisal submitForReview(Long id) {
        Appraisal a = allowed(id, "submit-review");
        Scoring.Result r = calculate(a, true);
        if (!r.complete()) throw new BusinessException(r.missing().stream().map(m -> "Missing: " + m + ".").toList());
        return move(a, Appraisal.Status.REVIEW, "SUBMIT_REVIEW", null);
    }

    @Transactional
    public Appraisal returnToSupervisor(Long id, String remarks) {
        return move(allowed(id, "return-to-supervisor"), Appraisal.Status.SUPERVISOR_REVIEW, "RETURN", required(remarks));
    }

    /** The reviewing officer approves. The calculation is frozen with the rules version it used. */
    @Transactional
    public Appraisal approve(Long id, String comment) {
        Appraisal a = allowed(id, "approve");
        if (a.getDemerits().stream().anyMatch(d -> d.getStatus() == Demerit.Status.PROPOSED)) {
            throw new BusinessException("Approve or overturn every proposed demerit first.");
        }
        Scoring.Result r = calculate(a, true);
        if (!r.complete()) throw new BusinessException(r.missing().stream().map(m -> "Missing: " + m + ".").toList());
        a.setReviewerComment(PerformanceSetupService.opt(comment, 4000));
        a.setResult(r);
        a.setNepi(r.nepi());
        a.setCategory(r.category());
        a.setApprovedBy(CurrentUser.name());
        a.setApprovedAt(Instant.now());
        move(a, Appraisal.Status.APPROVED, "APPROVE", PerformanceSetupService.opt(comment, 4000));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("gepi", r.gepi());
        details.put("dmi", r.dmi());
        details.put("nepi", r.nepi());
        details.put("category", r.category());
        details.put("policyVersionId", a.getPolicyVersionId());
        audit.record("APPROVE", ENTITY, id, "Approved appraisal " + id + ": NEPI " + PerformanceSetupService.fmt(Math.round(r.nepi() * 100) / 100.0)
                + " (" + r.category() + ")", null, details);
        return a;
    }

    @Transactional
    public Appraisal acknowledge(Long id, String comment) {
        Appraisal a = allowed(id, "acknowledge");
        if (comment != null && !comment.isBlank()) a.setEmployeeComment(PerformanceSetupService.opt(comment, 4000));
        a.setAcknowledgedAt(Instant.now());
        return move(a, Appraisal.Status.FINAL, "ACKNOWLEDGE", PerformanceSetupService.opt(comment, 4000));
    }

    @Transactional
    public Appraisal appeal(Long id, String reason) {
        Appraisal a = allowed(id, "appeal");
        a.setAppealReason(required(reason));
        return move(a, Appraisal.Status.APPEALED, "APPEAL", reason.trim());
    }

    /** Upheld: the result stands and is final. Revised: back to the supervisor to re-evaluate; the old result is cleared. */
    @Transactional
    public Appraisal decideAppeal(Long id, Appraisal.AppealOutcome outcome, String decision) {
        Appraisal a = allowed(id, "decide-appeal");
        if (outcome == null) throw new BusinessException("Choose whether the result is upheld or revised.");
        a.setAppealOutcome(outcome);
        a.setAppealDecision(required(decision));
        a.setAppealDecidedBy(CurrentUser.name());
        if (outcome == Appraisal.AppealOutcome.UPHELD) return move(a, Appraisal.Status.FINAL, "APPEAL_UPHELD", decision.trim());
        a.setResult(null);
        a.setNepi(null);
        a.setCategory(null);
        a.setApprovedBy(null);
        a.setApprovedAt(null);
        return move(a, Appraisal.Status.SUPERVISOR_REVIEW, "APPEAL_REVISED", decision.trim());
    }

    // ---- demerits --------------------------------------------------------------------------------------------------------

    public record DemeritInput(LocalDate eventDate, String description, String severity) {}

    @Transactional
    public Appraisal proposeDemerit(Long id, DemeritInput in) {
        Appraisal a = allowed(id, "propose-demerit");
        Period p = setup.period(a.getPeriodId());
        if (in.eventDate() == null || in.eventDate().isBefore(p.getStartDate()) || in.eventDate().isAfter(p.getEndDate())) {
            throw new BusinessException("The event must fall within " + p.getName() + " (" + p.getStartDate().format(EffectiveDated.DISPLAY) + " to "
                    + p.getEndDate().format(EffectiveDated.DISPLAY) + ").");
        }
        PolicyConfig.Severity s = policy(a).severity(in.severity() == null ? "" : in.severity());
        if (s == null) throw new BusinessException("Choose the severity.");
        Demerit d = new Demerit();
        d.setEventDate(in.eventDate());
        d.setDescription(PerformanceSetupService.text(in.description(), 4000, "Describe the established breach and the evidence for it."));
        d.setSeverity(s.code());
        d.setPoints(s.points());
        d.setProposedBy(CurrentUser.name());
        a.getDemerits().add(d);
        appraisals.flush();
        event(a, "DEMERIT_PROPOSED", a.getStatus(), a.getStatus(), s.name() + " (" + PerformanceSetupService.fmt(s.points()) + "): " + d.getDescription());
        return a;
    }

    @Transactional
    public Appraisal respondToDemerit(Long id, Long demeritId, String response) {
        Appraisal a = allowed(id, "respond-demerit");
        Demerit d = demerit(a, demeritId);
        if (d.getStatus() != Demerit.Status.PROPOSED) throw new BusinessException("This demerit has already been decided.");
        d.setEmployeeResponse(required(response));
        event(a, "DEMERIT_RESPONSE", a.getStatus(), a.getStatus(), response.trim());
        return a;
    }

    @Transactional
    public Appraisal decideDemerit(Long id, Long demeritId, boolean approve, String note) {
        Appraisal a = allowed(id, "decide-demerit");
        Demerit d = demerit(a, demeritId);
        if (d.getStatus() != Demerit.Status.PROPOSED) throw new BusinessException("This demerit has already been decided.");
        d.setStatus(approve ? Demerit.Status.APPROVED : Demerit.Status.OVERTURNED);
        d.setDecisionNote(required(note));
        d.setDecidedBy(CurrentUser.name());
        d.setDecidedAt(Instant.now());
        event(a, approve ? "DEMERIT_APPROVED" : "DEMERIT_OVERTURNED", a.getStatus(), a.getStatus(), note.trim());
        audit.record(approve ? "APPROVE" : "REJECT", "Demerit", d.getId(), (approve ? "Approved" : "Overturned") + " a demerit in appraisal " + id, note.trim(), null);
        return a;
    }

    private static Demerit demerit(Appraisal a, Long demeritId) {
        return a.getDemerits().stream().filter(d -> d.getId().equals(demeritId)).findFirst().orElseThrow(() -> new NotFoundException("Demerit", demeritId));
    }

    // ---- evidence --------------------------------------------------------------------------------------------------------

    @Transactional
    public void addEvidence(Long id, Long lineId, String fileName, byte[] content) {
        Appraisal a = allowed(id, "evidence");
        if (lineId == null) {
            attachmentService.store(Attachment.OwnerType.PERF_APPRAISAL, a.getId(), "appraisal " + id, fileName, content);
        } else {
            Line l = get(byId(a.getLines(), Line::getId), lineId, "Responsibility");
            attachmentService.store(Attachment.OwnerType.PERF_LINE, l.getId(), "appraisal " + id + " / " + l.getTitle(), fileName, content);
        }
        event(a, "EVIDENCE", a.getStatus(), a.getStatus(), fileName);
    }

    @Transactional
    public Attachment evidence(Long id, Long fileId) {
        Appraisal a = visible(id);
        Attachment f = attachments.findById(fileId).orElseThrow(() -> new NotFoundException("Evidence", fileId));
        boolean mine = (f.getOwnerType() == Attachment.OwnerType.PERF_APPRAISAL && f.getOwnerId().equals(a.getId()))
                || (f.getOwnerType() == Attachment.OwnerType.PERF_LINE && a.getLines().stream().anyMatch(l -> l.getId().equals(f.getOwnerId())));
        if (!mine) throw new NotFoundException("Evidence", fileId);
        audit.record("DOCUMENT_VIEW", "Attachment", fileId, "Viewed evidence " + f.getFileName() + " of appraisal " + id);
        return f;
    }

    @Transactional
    public void removeEvidence(Long id, Long fileId) {
        Appraisal a = allowed(id, "evidence");
        Attachment f = evidence(id, fileId);
        if (!f.getUploadedBy().equalsIgnoreCase(CurrentUser.name())) throw new BusinessException("Only the person who added evidence can remove it.");
        attachmentService.delete(f);
        event(a, "EVIDENCE_REMOVED", a.getStatus(), a.getStatus(), f.getFileName());
    }

    // ---- calculation -----------------------------------------------------------------------------------------------------

    public PolicyConfig policy(Appraisal a) {
        return setup.policy(a.getPolicyVersionId()).getConfig();
    }

    /** verified: the supervisor's figures and approved demerits; otherwise the employee's own figures. */
    public Scoring.Result calculate(Appraisal a, boolean verified) {
        return calculate(a, verified, Map.of(), Map.of());
    }

    public record PreviewLine(Long id, Double actual, boolean excluded) {}

    public record PreviewRating(Long id, Double score) {}

    /** verified: preview the supervisor's figures; otherwise the employee's own. */
    public record PreviewInput(boolean verified, List<PreviewLine> lines, List<PreviewRating> ratings) {}

    /**
     * The result the figures being typed would give, before they are saved: the same calculation as the saved result, so
     * the screen never shows a number the system would not produce. Nothing is stored.
     */
    @Transactional(readOnly = true)
    public Scoring.Result preview(Long id, PreviewInput in) {
        Appraisal a = visible(id);
        Map<Long, PreviewLine> lines = new java.util.HashMap<>();
        for (PreviewLine l : in.lines() == null ? List.<PreviewLine>of() : in.lines()) {
            if (l.id() == null) continue;
            if (l.actual() != null && l.actual() < 0) throw new BusinessException("An achievement cannot be negative.");
            lines.put(l.id(), l);
        }
        Map<Long, Double> ratings = new java.util.HashMap<>();
        for (PreviewRating r : in.ratings() == null ? List.<PreviewRating>of() : in.ratings()) {
            if (r.id() == null) continue;
            ratings.put(r.id(), score(r.score()));
        }
        return calculate(a, in.verified(), lines, ratings);
    }

    private Scoring.Result calculate(Appraisal a, boolean verified, Map<Long, PreviewLine> draftLines, Map<Long, Double> draftRatings) {
        List<Scoring.LineInput> lines = a.getLines().stream().map(l -> {
            PreviewLine d = draftLines.get(l.getId());
            Double actual = d != null ? d.actual() : verified ? l.getActual() : l.getSelfActual();
            boolean excluded = verified && (d != null ? d.excluded() : l.getExcludedReason() != null);
            return new Scoring.LineInput(l.getId(), l.getTitle(), l.getDirection(), l.getTarget(), l.getWeight(), l.getCap(), actual, excluded);
        }).toList();
        List<Scoring.RatingInput> ratings = a.getRatings().stream().map(r -> new Scoring.RatingInput(r.getId(), r.getName(), r.getComponent().name(),
                r.getWeight(), draftRatings.containsKey(r.getId()) ? draftRatings.get(r.getId()) : verified ? r.getScore() : r.getSelfScore())).toList();
        double demerits = verified ? a.getDemerits().stream().filter(d -> d.getStatus() == Demerit.Status.APPROVED).mapToDouble(Demerit::getPoints).sum() : 0;
        return Scoring.calculate(policy(a), lines, ratings, demerits);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    private Appraisal move(Appraisal a, Appraisal.Status to, String action, String remarks) {
        Appraisal.Status from = a.getStatus();
        a.setStatus(to);
        event(a, action, from, to, remarks);
        if (!action.equals("APPROVE")) {
            audit.record(action, ENTITY, a.getId(), "Appraisal " + a.getId() + ": " + label(from) + " to " + label(to), remarks, null);
        }
        return a;
    }

    private void event(Appraisal a, String action, Appraisal.Status from, Appraisal.Status to, String remarks) {
        Event e = new Event();
        e.setAppraisalId(a.getId());
        e.setUsername(CurrentUser.name());
        e.setAction(action);
        e.setFromStatus(from == null ? null : from.name());
        e.setToStatus(to == null ? null : to.name());
        e.setRemarks(remarks);
        events.save(e);
    }

    private static String required(String remarks) {
        if (remarks == null || remarks.isBlank()) throw new BusinessException("Enter remarks that explain the decision.");
        if (remarks.strip().length() > 4000) throw new BusinessException("Keep the remarks to 4000 characters.");
        return remarks.strip();
    }

    private static Double score(Double s) {
        if (s != null && (s < 0 || s > 100)) throw new BusinessException("A rating must be from 0 to 100.");
        return s;
    }

    private static <T> Map<Long, T> byId(List<T> list, java.util.function.Function<T, Long> id) {
        return list.stream().collect(Collectors.toMap(id, x -> x));
    }

    private static <T> T get(Map<Long, T> map, Long id, String what) {
        T t = map.get(id);
        if (t == null) throw new NotFoundException(what, id);
        return t;
    }
}
