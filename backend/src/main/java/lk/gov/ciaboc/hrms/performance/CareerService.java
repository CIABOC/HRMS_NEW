package lk.gov.ciaboc.hrms.performance;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.establishment.Employee;
import lk.gov.ciaboc.hrms.establishment.EmployeeRepository;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decision support for salary increments and promotions (concept note v1.0). The system calculates and shows the
 * breakdown; only the competent authority decides, and an increment is never withheld automatically.
 */
@Service
@RequiredArgsConstructor
public class CareerService {

    private final AppraisalRepository appraisals;
    private final IncrementRepository increments;
    private final PromotionAssessmentRepository assessments;
    private final PeriodRepository periods;
    private final EmployeeRepository employees;
    private final PerformanceSetupService setup;
    private final AccessScope scope;
    private final AuditService audit;

    // ---- increments ------------------------------------------------------------------------------------------------------

    public record IncrementRow(Long appraisalId, Long employeeId, String employeeNo, String employeeName, Double nepi, String category,
            String recommendation, boolean performanceOk, Increment increment, Double newBasic, boolean eligible) {}

    @Transactional(readOnly = true)
    public List<IncrementRow> increments(Long periodId) {
        Period p = setup.period(periodId);
        PolicyConfig policy = setup.policy(p.getPolicyVersionId()).getConfig();
        Map<Long, Employee> people = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, e -> e));
        return appraisals.findByPeriodId(periodId).stream()
                .filter(a -> a.getStatus() == Appraisal.Status.FINAL && a.getNepi() != null && inScope(Permission.PERFORMANCE_MANAGE, a.getEmployeeId()))
                .sorted(Comparator.comparing(a -> people.get(a.getEmployeeId()).getEmployeeNo()))
                .map(a -> {
                    Employee e = people.get(a.getEmployeeId());
                    Increment i = increments.findByAppraisalId(a.getId()).orElse(null);
                    boolean ok = a.getNepi() >= policy.incrementMinNepi();
                    Double newBasic = i != null && i.getDecision() == Increment.Decision.APPROVED && i.getCurrentBasic() != null && i.getIncrementAmount() != null
                            ? i.getCurrentBasic() + i.getIncrementAmount() : null;
                    boolean eligible = i != null && i.isPerformanceOk() && Boolean.TRUE.equals(i.getEfficiencyBarOk()) && Boolean.TRUE.equals(i.getServiceOk())
                            && i.getDecision() == Increment.Decision.APPROVED;
                    return new IncrementRow(a.getId(), e.getId(), e.getEmployeeNo(), e.getNameWithInitials(), a.getNepi(), a.getCategory(),
                            policy.band(a.getNepi()).recommendation(), ok, i, newBasic, eligible);
                }).toList();
    }

    public record PrepareInput(Double currentBasic, Double incrementAmount, Boolean efficiencyBarOk, Boolean serviceOk) {}

    /** HR records E (efficiency bar) and R (other service requirements) and the prescribed amount. P comes from the NEPI. */
    @Transactional
    public Increment prepare(Long appraisalId, PrepareInput in) {
        Appraisal a = finalAppraisal(appraisalId, Permission.PERFORMANCE_MANAGE);
        Increment i = increments.findByAppraisalId(appraisalId).orElseGet(Increment::new);
        if (i.getDecision() != Increment.Decision.PENDING) throw new BusinessException("The increment has already been decided.");
        if (in.currentBasic() == null || in.currentBasic() < 0) throw new BusinessException("Enter the current monthly basic salary.");
        if (in.incrementAmount() == null || in.incrementAmount() < 0) throw new BusinessException("Enter the prescribed increment amount of the salary scale.");
        if (in.efficiencyBarOk() == null || in.serviceOk() == null) throw new BusinessException("Record whether the efficiency bar and the other service requirements are satisfied.");
        PolicyConfig policy = setup.policy(a.getPolicyVersionId()).getConfig();
        i.setAppraisalId(appraisalId);
        i.setPerformanceOk(a.getNepi() >= policy.incrementMinNepi());
        i.setCurrentBasic(in.currentBasic());
        i.setIncrementAmount(in.incrementAmount());
        i.setEfficiencyBarOk(in.efficiencyBarOk());
        i.setServiceOk(in.serviceOk());
        i.setPreparedBy(CurrentUser.name());
        i.setPreparedAt(Instant.now());
        increments.saveAndFlush(i);
        audit.record("UPDATE", "Increment", i.getId(), "Prepared the increment recommendation of appraisal " + appraisalId);
        return i;
    }

    public record DecideInput(Increment.Decision decision, String reason, String authorityRef) {}

    /**
     * A = competent authority approval. Withholding or deferring needs a reason; so does approving when P, E or R is not
     * satisfied, because that is an exception the record must explain.
     */
    @Transactional
    public Increment decide(Long appraisalId, DecideInput in) {
        finalAppraisal(appraisalId, Permission.PERFORMANCE_DECIDE);
        Increment i = increments.findByAppraisalId(appraisalId).orElseThrow(() -> new BusinessException("HR has not prepared this increment yet."));
        if (i.getDecision() != Increment.Decision.PENDING) throw new BusinessException("The increment has already been decided.");
        if (i.getPreparedBy().equalsIgnoreCase(CurrentUser.name())) throw new BusinessException("You prepared this recommendation, so someone else must decide on it.");
        if (in.decision() == null || in.decision() == Increment.Decision.PENDING) throw new BusinessException("Choose the decision.");
        boolean allMet = i.isPerformanceOk() && Boolean.TRUE.equals(i.getEfficiencyBarOk()) && Boolean.TRUE.equals(i.getServiceOk());
        String reason = PerformanceSetupService.opt(in.reason(), 4000);
        if (in.decision() != Increment.Decision.APPROVED && reason == null) throw new BusinessException("Enter the reason for withholding or deferring the increment.");
        if (in.decision() == Increment.Decision.APPROVED && !allMet && reason == null) {
            throw new BusinessException("Not every requirement is satisfied. Enter the reason for approving it all the same.");
        }
        i.setDecision(in.decision());
        i.setDecisionReason(reason);
        i.setAuthorityRef(PerformanceSetupService.opt(in.authorityRef(), 120));
        i.setDecidedBy(CurrentUser.name());
        i.setDecidedAt(Instant.now());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("P", i.isPerformanceOk());
        details.put("E", i.getEfficiencyBarOk());
        details.put("R", i.getServiceOk());
        details.put("currentBasic", i.getCurrentBasic());
        details.put("increment", i.getIncrementAmount());
        details.put("newBasic", in.decision() == Increment.Decision.APPROVED ? i.getCurrentBasic() + i.getIncrementAmount() : null);
        audit.record(in.decision() == Increment.Decision.APPROVED ? "APPROVE" : "REJECT", "Increment", i.getId(),
                "Increment of appraisal " + appraisalId + ": " + in.decision().name().toLowerCase(), reason, details);
        return i;
    }

    private Appraisal finalAppraisal(Long appraisalId, Permission p) {
        Appraisal a = appraisals.findById(appraisalId).orElseThrow(() -> new NotFoundException("Appraisal", appraisalId));
        if (!inScope(p, a.getEmployeeId())) throw new OutOfScopeException("This employee works outside the units you are responsible for.");
        if (a.getStatus() != Appraisal.Status.FINAL || a.getNepi() == null) throw new BusinessException("The appraisal is not final yet.");
        return a;
    }

    // ---- promotions ------------------------------------------------------------------------------------------------------

    public record Career(Long employeeId, String employeeNo, String employeeName, Scoring.Cpi cpi, PolicyConfig.PriWeights priWeights,
            List<PromotionAssessment> assessments) {}

    /** CPI from the final appraisals, latest last, using the weights of the rules in force today. */
    @Transactional(readOnly = true)
    public Career career(Long employeeId) {
        Employee e = employees.findById(employeeId).orElseThrow(() -> new NotFoundException("Employee", employeeId));
        if (!inScope(Permission.PERFORMANCE_MANAGE, employeeId)) throw new OutOfScopeException(e.getNameWithInitials() + " works outside the units you are responsible for.");
        PolicyConfig policy = setup.policyOn(setup.today()).getConfig();
        Map<Long, Period> byId = periods.findAll().stream().collect(Collectors.toMap(Period::getId, p -> p));
        List<Appraisal> list = appraisals.findByEmployeeIdAndStatusOrderByIdAsc(employeeId, Appraisal.Status.FINAL).stream()
                .filter(a -> a.getNepi() != null)
                .sorted(Comparator.comparing(a -> byId.get(a.getPeriodId()).getEndDate())).toList();
        Scoring.Cpi cpi = Scoring.cpi(list.stream().map(a -> byId.get(a.getPeriodId()).getName()).toList(), list.stream().map(Appraisal::getNepi).toList(),
                policy.cpiWeights(), policy.cpiMinYearNepi());
        return new Career(e.getId(), e.getEmployeeNo(), e.getNameWithInitials(), cpi, policy.priWeights(), assessments.findByEmployeeIdOrderByIdDesc(employeeId));
    }

    public record PriInput(String scheme, Double qualifications, Double experience, Double merit, String notes, boolean save) {}

    public record PriResult(Scoring.Cpi cpi, Scoring.Pri pri, List<String> cautions) {}

    /** PRI = weighted C, Q, E, M. Mandatory qualifications, service periods, seniority, examinations and cadre are assessed separately. */
    @Transactional
    public PriResult pri(Long employeeId, PriInput in) {
        Career c = career(employeeId);
        if (c.cpi().cpi() == null) throw new BusinessException("There is no final appraisal yet, so the Career Performance Index cannot be calculated.");
        double q = part(in.qualifications(), "qualifications and competencies");
        double e = part(in.experience(), "experience and service");
        double m = part(in.merit(), "merit assessment");
        Scoring.Pri pri = Scoring.pri(c.priWeights(), c.cpi().cpi(), q, e, m);
        List<String> cautions = new ArrayList<>();
        cautions.add("Decision support only: mandatory qualifications, service periods, seniority, examinations and cadre availability are assessed separately.");
        if (!c.cpi().allYearsSatisfactory()) cautions.add("At least one period is below the minimum yearly NEPI of "
                + PerformanceSetupService.fmt(c.cpi().minimum()) + ". A high average cannot override this requirement.");
        if (c.cpi().periods().size() < c.cpi().periodsExpected()) cautions.add("Only " + c.cpi().periods().size() + " of the "
                + c.cpi().periodsExpected() + " periods of the scheme have a final appraisal; the available weights were scaled to 100%.");
        if (in.save()) {
            PromotionAssessment a = new PromotionAssessment();
            a.setEmployeeId(employeeId);
            a.setScheme(PerformanceSetupService.text(in.scheme(), 250, "Enter the promotion scheme or post being assessed."));
            Map<String, Object> breakdown = new LinkedHashMap<>();
            breakdown.put("cpi", c.cpi());
            breakdown.put("pri", pri);
            breakdown.put("cautions", cautions);
            a.setBreakdown(breakdown);
            a.setCpi(c.cpi().cpi());
            a.setPri(pri.pri());
            a.setNotes(PerformanceSetupService.opt(in.notes(), 4000));
            a.setAssessedBy(CurrentUser.name());
            assessments.save(a);
            audit.record("CREATE", "Promotion assessment", a.getId(), "Recorded a promotion readiness assessment for " + c.employeeNo() + " (" + a.getScheme() + ")");
        }
        return new PriResult(c.cpi(), pri, cautions);
    }

    private static double part(Double v, String what) {
        if (v == null || v < 0 || v > 100) throw new BusinessException("Enter the " + what + " score from 0 to 100.");
        return v;
    }

    // ---- reports ---------------------------------------------------------------------------------------------------------

    public record ReportRow(Long appraisalId, String employeeNo, String employeeName, String status, Double nepi, String category, String supervisor,
            String reviewer) {}

    public record Report(String period, Map<String, Long> byStatus, Map<String, Long> byCategory, Double averageNepi, List<ReportRow> rows) {}

    @Transactional(readOnly = true)
    public Report report(Long periodId) {
        Period p = setup.period(periodId);
        PolicyConfig policy = setup.policy(p.getPolicyVersionId()).getConfig();
        Map<Long, Employee> people = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, e -> e));
        List<Appraisal> list = appraisals.findByPeriodId(periodId).stream().filter(a -> inScope(Permission.PERFORMANCE_MANAGE, a.getEmployeeId()))
                .sorted(Comparator.comparing(a -> people.get(a.getEmployeeId()).getEmployeeNo())).toList();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Appraisal.Status s : Appraisal.Status.values()) byStatus.put(s.name(), list.stream().filter(a -> a.getStatus() == s).count());
        Map<String, Long> byCategory = new LinkedHashMap<>();
        policy.bands().stream().sorted(Comparator.comparingDouble(PolicyConfig.Band::min).reversed())
                .forEach(b -> byCategory.put(b.category(), list.stream().filter(a -> b.category().equals(a.getCategory())).count()));
        OptionalDouble avg = list.stream().filter(a -> a.getNepi() != null).mapToDouble(Appraisal::getNepi).average();
        return new Report(p.getName(), byStatus, byCategory, avg.isPresent() ? avg.getAsDouble() : null, list.stream().map(a -> {
            Employee e = people.get(a.getEmployeeId());
            return new ReportRow(a.getId(), e.getEmployeeNo(), e.getNameWithInitials(), a.getStatus().name(), a.getNepi(), a.getCategory(), a.getSupervisor(), a.getReviewer());
        }).toList());
    }

    private boolean inScope(Permission p, Long employeeId) {
        Set<Long> mine = scope.units(p);
        if (mine == null) return true;
        return scope.unitsOfEmployees().getOrDefault(employeeId, Set.of()).stream().anyMatch(mine::contains);
    }
}
