package lk.gov.ciaboc.hrms.performance;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.establishment.Employee;
import lk.gov.ciaboc.hrms.establishment.EmployeeRepository;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Appraisals, increments and promotion readiness. Who may act on an appraisal depends on the part the user plays in it
 * (employee, supervisor, reviewing officer, HR, decision maker), which the service checks for every action.
 */
@RestController
@RequestMapping("/api/performance")
@RequiredArgsConstructor
public class AppraisalController {

    private final AppraisalService service;
    private final CareerService career;
    private final PerformanceSetupService setup;
    private final EmployeeRepository employees;
    private final AppUserRepository users;
    private final EventRepository events;
    private final IncrementRepository increments;
    private final AttachmentRepository attachments;
    private final AttachmentService attachmentService;

    // ---- views -----------------------------------------------------------------------------------------------------------

    public record Summary(Long id, Long periodId, String period, Long employeeId, String employeeNo, String employeeName, String supervisor,
            String reviewer, String status, Double nepi, String category, Set<AppraisalService.Part> parts, boolean actionNeeded) {}

    public record View(Long id, Period period, Long employeeId, String employeeNo, String employeeName, boolean employeeHasAccount, String supervisor,
            String reviewer, String status, String statusLabel, boolean employeeAgreed, boolean supervisorAgreed, String employeeComment,
            String supervisorComment, String reviewerComment, String appealReason, String appealOutcome, String appealDecision, String appealDecidedBy,
            Instant acknowledgedAt, String approvedBy, Instant approvedAt, Long policyVersionId, PolicyConfig policy, List<Line> lines,
            List<Rating> ratings, List<Demerit> demerits, Scoring.Result result, Scoring.Result selfResult, Scoring.Result frozenResult,
            Double nepi, String category, List<String> planProblems, Set<AppraisalService.Part> parts, List<String> actions,
            List<AttachmentRepository.Info> evidence, Map<Long, List<AttachmentRepository.Info>> lineEvidence, List<Event> history,
            Increment increment, int version) {}

    private Summary summary(Appraisal a, Map<Long, Employee> people, Map<Long, Period> periods) {
        Employee e = people.get(a.getEmployeeId());
        Set<AppraisalService.Part> parts = service.parts(a);
        List<String> actions = service.actions(a, parts);
        boolean needed = actions.stream().anyMatch(x -> !x.equals("evidence") && !x.equals("people") && !x.equals("delete")
                && !x.equals("propose-demerit"));
        return new Summary(a.getId(), a.getPeriodId(), periods.get(a.getPeriodId()).getName(), e.getId(), e.getEmployeeNo(), e.getNameWithInitials(),
                a.getSupervisor(), a.getReviewer(), a.getStatus().name(), a.getNepi(), a.getCategory(), parts, needed);
    }

    private View view(Appraisal a) {
        Employee e = employees.findById(a.getEmployeeId()).orElseThrow(() -> new NotFoundException("Employee", a.getEmployeeId()));
        Set<AppraisalService.Part> parts = service.parts(a);
        boolean finalised = a.getResult() != null;
        Map<Long, List<AttachmentRepository.Info>> lineEvidence = new LinkedHashMap<>();
        for (Line l : a.getLines()) lineEvidence.put(l.getId(), attachments.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.PERF_LINE, l.getId()));
        return new View(a.getId(), setup.period(a.getPeriodId()), e.getId(), e.getEmployeeNo(), e.getNameWithInitials(),
                users.findByEmployeeId(e.getId()).isPresent(), a.getSupervisor(), a.getReviewer(), a.getStatus().name(), AppraisalService.label(a.getStatus()),
                a.isEmployeeAgreed(), a.isSupervisorAgreed(), a.getEmployeeComment(), a.getSupervisorComment(), a.getReviewerComment(),
                a.getAppealReason(), a.getAppealOutcome() == null ? null : a.getAppealOutcome().name(), a.getAppealDecision(), a.getAppealDecidedBy(),
                a.getAcknowledgedAt(), a.getApprovedBy(), a.getApprovedAt(), a.getPolicyVersionId(), service.policy(a), a.getLines(), a.getRatings(),
                a.getDemerits(), service.calculate(a, true), service.calculate(a, false), finalised ? a.getResult() : null, a.getNepi(), a.getCategory(),
                a.getStatus() == Appraisal.Status.PLANNING ? service.planProblems(a) : List.of(), parts, service.actions(a, parts),
                attachments.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.PERF_APPRAISAL, a.getId()), lineEvidence,
                events.findByAppraisalIdOrderByIdAsc(a.getId()), increments.findByAppraisalId(a.getId()).orElse(null), a.getVersion());
    }

    @GetMapping("/appraisals")
    @Transactional(readOnly = true)
    public List<Summary> list(@RequestParam(required = false) Long periodId) {
        Map<Long, Employee> people = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, e -> e));
        Map<Long, Period> periods = setup.periods().stream().collect(Collectors.toMap(Period::getId, p -> p));
        return service.list(periodId).stream().map(a -> summary(a, people, periods)).toList();
    }

    @GetMapping("/appraisals/{id}")
    @Transactional(readOnly = true)
    public View get(@PathVariable Long id) {
        return view(service.visible(id));
    }

    /** Users who can be chosen as supervisor or reviewing officer. */
    public record Officer(String username, String displayName, Long employeeId) {}

    @GetMapping("/officers")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE')")
    public List<Officer> officers() {
        return users.findAll().stream().filter(AppUser::isActive).sorted(Comparator.comparing(AppUser::getDisplayName, String.CASE_INSENSITIVE_ORDER))
                .map(u -> new Officer(u.getUsername(), u.getDisplayName(), u.getEmployeeId())).toList();
    }

    // ---- lifecycle -------------------------------------------------------------------------------------------------------

    @PostMapping("/appraisals")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE')")
    @Transactional
    public View create(@RequestBody AppraisalService.CreateInput in) {
        return view(service.create(in));
    }

    public record PeopleInput(String supervisor, String reviewer, String reason) {}

    @PutMapping("/appraisals/{id}/people")
    @Transactional
    public View people(@PathVariable Long id, @RequestBody PeopleInput in) {
        return view(service.changePeople(id, in.supervisor(), in.reviewer(), in.reason()));
    }

    public record Remarks(String remarks) {}

    @PostMapping("/appraisals/{id}/delete")
    public void delete(@PathVariable Long id, @RequestBody Remarks in) {
        service.delete(id, in.remarks());
    }

    @PutMapping("/appraisals/{id}/plan")
    @Transactional
    public View plan(@PathVariable Long id, @RequestBody AppraisalService.PlanInput in) {
        return view(service.plan(id, in));
    }

    public record SetChoice(Long kpiSetId) {}

    @PostMapping("/appraisals/{id}/apply-set")
    @Transactional
    public View applySet(@PathVariable Long id, @RequestBody SetChoice in) {
        return view(service.applyKpiSet(id, in.kpiSetId()));
    }

    @PostMapping("/appraisals/{id}/agree")
    @Transactional
    public View agree(@PathVariable Long id) {
        return view(service.agree(id));
    }

    @PutMapping("/appraisals/{id}/self")
    @Transactional
    public View self(@PathVariable Long id, @RequestBody AppraisalService.SelfInput in) {
        return view(service.saveSelf(id, in));
    }

    /** What the figures being typed would give. Nothing is saved. */
    @PostMapping("/appraisals/{id}/preview")
    public Scoring.Result preview(@PathVariable Long id, @RequestBody AppraisalService.PreviewInput in) {
        return service.preview(id, in);
    }

    @PostMapping("/appraisals/{id}/submit-self")
    @Transactional
    public View submitSelf(@PathVariable Long id) {
        return view(service.submitSelf(id));
    }

    @PutMapping("/appraisals/{id}/evaluation")
    @Transactional
    public View evaluate(@PathVariable Long id, @RequestBody AppraisalService.EvalInput in) {
        return view(service.evaluate(id, in));
    }

    @PostMapping("/appraisals/{id}/return-to-employee")
    @Transactional
    public View returnToEmployee(@PathVariable Long id, @RequestBody Remarks in) {
        return view(service.returnToEmployee(id, in.remarks()));
    }

    @PostMapping("/appraisals/{id}/submit-review")
    @Transactional
    public View submitReview(@PathVariable Long id) {
        return view(service.submitForReview(id));
    }

    @PostMapping("/appraisals/{id}/return-to-supervisor")
    @Transactional
    public View returnToSupervisor(@PathVariable Long id, @RequestBody Remarks in) {
        return view(service.returnToSupervisor(id, in.remarks()));
    }

    @PostMapping("/appraisals/{id}/approve")
    @Transactional
    public View approve(@PathVariable Long id, @RequestBody Remarks in) {
        return view(service.approve(id, in.remarks()));
    }

    @PostMapping("/appraisals/{id}/acknowledge")
    @Transactional
    public View acknowledge(@PathVariable Long id, @RequestBody Remarks in) {
        return view(service.acknowledge(id, in.remarks()));
    }

    @PostMapping("/appraisals/{id}/appeal")
    @Transactional
    public View appeal(@PathVariable Long id, @RequestBody Remarks in) {
        return view(service.appeal(id, in.remarks()));
    }

    public record AppealDecision(Appraisal.AppealOutcome outcome, String remarks) {}

    @PostMapping("/appraisals/{id}/appeal-decision")
    @Transactional
    public View decideAppeal(@PathVariable Long id, @RequestBody AppealDecision in) {
        return view(service.decideAppeal(id, in.outcome(), in.remarks()));
    }

    // ---- demerits --------------------------------------------------------------------------------------------------------

    @PostMapping("/appraisals/{id}/demerits")
    @Transactional
    public View proposeDemerit(@PathVariable Long id, @RequestBody AppraisalService.DemeritInput in) {
        return view(service.proposeDemerit(id, in));
    }

    @PostMapping("/appraisals/{id}/demerits/{demeritId}/response")
    @Transactional
    public View respond(@PathVariable Long id, @PathVariable Long demeritId, @RequestBody Remarks in) {
        return view(service.respondToDemerit(id, demeritId, in.remarks()));
    }

    public record DemeritDecision(boolean approve, String remarks) {}

    @PostMapping("/appraisals/{id}/demerits/{demeritId}/decision")
    @Transactional
    public View decideDemerit(@PathVariable Long id, @PathVariable Long demeritId, @RequestBody DemeritDecision in) {
        return view(service.decideDemerit(id, demeritId, in.approve(), in.remarks()));
    }

    // ---- evidence --------------------------------------------------------------------------------------------------------

    @PostMapping("/appraisals/{id}/evidence")
    @Transactional
    public View addEvidence(@PathVariable Long id, @RequestParam(required = false) Long lineId, @RequestParam MultipartFile file) throws IOException {
        service.addEvidence(id, lineId, file.getOriginalFilename(), file.getBytes());
        return view(service.visible(id));
    }

    @GetMapping("/appraisals/{id}/evidence/{fileId}")
    @Transactional
    public ResponseEntity<byte[]> evidence(@PathVariable Long id, @PathVariable Long fileId) {
        return attachmentService.download(service.evidence(id, fileId));
    }

    @DeleteMapping("/appraisals/{id}/evidence/{fileId}")
    @Transactional
    public View removeEvidence(@PathVariable Long id, @PathVariable Long fileId) {
        service.removeEvidence(id, fileId);
        return view(service.visible(id));
    }

    // ---- increments, promotions and reports --------------------------------------------------------------------------------

    @GetMapping("/periods/{periodId}/increments")
    @PreAuthorize("hasAnyAuthority('PERFORMANCE_MANAGE', 'PERFORMANCE_DECIDE')")
    public List<CareerService.IncrementRow> increments(@PathVariable Long periodId) {
        return career.increments(periodId);
    }

    @PutMapping("/appraisals/{id}/increment")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE')")
    public Increment prepareIncrement(@PathVariable Long id, @RequestBody CareerService.PrepareInput in) {
        return career.prepare(id, in);
    }

    @PostMapping("/appraisals/{id}/increment/decision")
    @PreAuthorize("hasAuthority('PERFORMANCE_DECIDE')")
    public Increment decideIncrement(@PathVariable Long id, @RequestBody CareerService.DecideInput in) {
        return career.decide(id, in);
    }

    @GetMapping("/careers/{employeeId}")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE')")
    public CareerService.Career career(@PathVariable Long employeeId) {
        return career.career(employeeId);
    }

    @PostMapping("/careers/{employeeId}/pri")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE')")
    public CareerService.PriResult pri(@PathVariable Long employeeId, @RequestBody CareerService.PriInput in) {
        return career.pri(employeeId, in);
    }

    @GetMapping("/periods/{periodId}/report")
    @PreAuthorize("hasAnyAuthority('PERFORMANCE_MANAGE', 'AUDIT_VIEW')")
    public CareerService.Report report(@PathVariable Long periodId) {
        return career.report(periodId);
    }

    @GetMapping("/periods/{periodId}/report.csv")
    @PreAuthorize("hasAuthority('PERFORMANCE_MANAGE') and hasAuthority('EXPORT')")
    public ResponseEntity<byte[]> reportCsv(@PathVariable Long periodId) {
        CareerService.Report r = career.report(periodId);
        StringBuilder sb = new StringBuilder("﻿Appraisal,Employee No,Name,Status,NEPI,Category,Supervisor,Reviewing officer\r\n");
        for (CareerService.ReportRow row : r.rows()) {
            sb.append(row.appraisalId()).append(',').append(csv(row.employeeNo())).append(',').append(csv(row.employeeName())).append(',')
                    .append(row.status()).append(',').append(row.nepi() == null ? "" : String.format(Locale.ROOT, "%.2f", row.nepi())).append(',')
                    .append(csv(row.category())).append(',').append(csv(row.supervisor())).append(',').append(csv(row.reviewer())).append("\r\n");
        }
        return ResponseEntity.ok().header("Content-Type", "text/csv; charset=UTF-8")
                .header("Content-Disposition", "attachment; filename=\"performance-" + periodId + ".csv\"")
                .body(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String csv(String s) {
        if (s == null) return "";
        String v = s;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
