package lk.gov.ciaboc.hrms.cadre;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.Csv;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/cadre")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ORG_VIEW')")
public class CadreController {

    private final CadreService service;
    private final CadreReportService reports;
    private final AttachmentService attachments;
    private final AuditService audit;
    private final Clock clock;

    // ---- reports -------------------------------------------------------------------------------------------------

    @GetMapping("/report")
    public List<CadreReportService.Row> report(@RequestParam(required = false) LocalDate asOf,
            @RequestParam(defaultValue = "LINE") CadreReportService.GroupBy groupBy) {
        return reports.report(orToday(asOf), groupBy);
    }

    @GetMapping("/report.csv")
    @PreAuthorize("hasAuthority('EXPORT')")
    public ResponseEntity<byte[]> exportReport(@RequestParam(required = false) LocalDate asOf,
            @RequestParam(defaultValue = "LINE") CadreReportService.GroupBy groupBy) {
        LocalDate date = orToday(asOf);
        audit.record("EXPORT", "Cadre report", null, "Exported cadre versus actual as of " + date + " by " + groupBy.name().toLowerCase());
        return Csv.file("cadre-vs-actual-" + date + ".csv",
                List.of("Unit", "Designation", "Grade", "Approved", "Filled", "Vacant", "Acting", "Temporarily covered", "Frozen", "Excess"),
                reports.report(date, groupBy).stream().<List<?>>map(r -> Arrays.asList(r.unit(), r.designation(), r.grade(), r.approved(), r.filled(),
                        r.vacant(), r.acting(), r.temporary(), r.frozen(), r.excess())).toList());
    }

    @GetMapping("/history")
    public List<CadreReportService.HistoryRow> history(@RequestParam(required = false) Long designationId, @RequestParam(required = false) Long unitId) {
        return reports.history(designationId, unitId);
    }

    @GetMapping("/history.csv")
    @PreAuthorize("hasAuthority('EXPORT')")
    public ResponseEntity<byte[]> exportHistory(@RequestParam(required = false) Long designationId, @RequestParam(required = false) Long unitId) {
        audit.record("EXPORT", "Cadre report", null, "Exported cadre history");
        return Csv.file("cadre-history.csv",
                List.of("Unit", "Designation", "Grade", "Previous", "Approved", "From", "To", "Change no.", "Approving authority", "Reference", "Exception", "Approved by"),
                reports.history(designationId, unitId).stream().<List<?>>map(r -> Arrays.asList(r.unit(), r.designation(), r.grade(), r.previous(),
                        r.approved(), r.from(), r.replacedSameDay() ? "replaced the same day" : r.lastDay(), r.sourceNo(), r.approvingAuthority(),
                        r.referenceNo(), r.exceptionReason(), r.approvedBy())).toList());
    }

    private LocalDate orToday(LocalDate d) {
        return d == null ? LocalDate.now(clock) : d;
    }

    // ---- change requests ----------------------------------------------------------------------------------------

    public record RequestInput(@NotNull Long designationId, @NotNull Long gradeId, @NotNull Long unitId, @NotNull @Min(0) @Max(5000) Integer newCount,
            @NotNull LocalDate effectiveDate, @NotBlank @Size(max = 200) String approvingAuthority, @NotBlank @Size(max = 120) String referenceNo,
            @Size(max = 2000) String reason, PostStatus reductionAction, @Size(max = 2000) String exceptionReason) {
        CadreService.Input toInput() {
            return new CadreService.Input(designationId, gradeId, unitId, newCount, effectiveDate, approvingAuthority, referenceNo, reason,
                    reductionAction, exceptionReason);
        }
    }

    public record Decision(@Size(max = 2000) String remarks) {}

    @GetMapping("/baseline")
    public CadreService.Baseline baseline(@RequestParam Long designationId, @RequestParam Long gradeId, @RequestParam Long unitId,
            @RequestParam(required = false) LocalDate date) {
        return service.baseline(new CadreLedger.Line(designationId, gradeId, unitId), orToday(date));
    }

    @GetMapping("/requests")
    public List<CadreService.RequestDto> list() {
        return service.list();
    }

    @GetMapping("/requests/{id}")
    public CadreService.RequestDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping("/requests")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    public CadreService.RequestDto create(@Valid @RequestBody RequestInput in) {
        return service.create(in.toInput());
    }

    @PutMapping("/requests/{id}")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    public CadreService.RequestDto update(@PathVariable Long id, @Valid @RequestBody RequestInput in) {
        return service.update(id, in.toInput());
    }

    @DeleteMapping("/requests/{id}")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable Long id) {
        service.discard(id);
    }

    @PostMapping("/requests/{id}/submit")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    public CadreService.RequestDto submit(@PathVariable Long id) {
        return service.submit(id);
    }

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public CadreService.RequestDto approve(@PathVariable Long id, @RequestBody Decision d) {
        return service.approve(id, d.remarks());
    }

    @PostMapping("/requests/{id}/return")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public CadreService.RequestDto returnForCorrection(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, RequestStatus.RETURNED, d.remarks());
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public CadreService.RequestDto reject(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, RequestStatus.REJECTED, d.remarks());
    }

    @PostMapping("/requests/{id}/attachments")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void attach(@PathVariable Long id, @RequestParam MultipartFile file) throws IOException {
        service.attach(id, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/requests/{id}/attachments/{attachmentId}")
    @Transactional
    public ResponseEntity<byte[]> download(@PathVariable Long id, @PathVariable Long attachmentId) {
        return attachments.download(attachments.find(Attachment.OwnerType.CADRE_REQUEST, id, attachmentId));
    }

    @DeleteMapping("/requests/{id}/attachments/{attachmentId}")
    @PreAuthorize("hasAuthority('CADRE_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void detach(@PathVariable Long id, @PathVariable Long attachmentId) {
        service.detach(id, attachmentId);
    }
}
