package lk.gov.ciaboc.hrms.recruitment;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import lk.gov.ciaboc.hrms.common.Csv;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Job adverts and the applications received for them, for HR staff. */
@RestController
@RequestMapping("/api/recruitment/adverts")
@RequiredArgsConstructor
public class RecruitmentController {

    private final RecruitmentService service;

    public record AdvertInput(String title, Long designationId, Long gradeId, List<Long> postIds, String description, String requirements,
            String selectionMethod, String salaryScale, LocalDate closingDate, Long sorId) {
        RecruitmentService.Input toInput() {
            return new RecruitmentService.Input(title, designationId, gradeId, postIds, description, requirements, selectionMethod, salaryScale, closingDate,
                    sorId);
        }
    }

    public record Reason(String reason) {}

    public record Decision(String remarks) {}

    public record StatusInput(JobApplication.Status status, String note, Integer version) {}

    @GetMapping
    @PreAuthorize("hasAnyAuthority('RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'AUDIT_VIEW')")
    public List<RecruitmentService.Summary> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()") // approvers named in the workflow may see the advert they decide
    public RecruitmentService.AdvertDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto create(@RequestBody AdvertInput in) {
        return service.create(in.toInput());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto update(@PathVariable Long id, @RequestBody AdvertInput in) {
        return service.update(id, in.toInput());
    }

    @PostMapping("/{id}/discard")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto discard(@PathVariable Long id, @RequestBody(required = false) Reason r) {
        return service.discard(id, r == null ? null : r.reason());
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto submit(@PathVariable Long id) {
        return service.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()") // who may decide is the workflow's business
    public RecruitmentService.AdvertDto approve(@PathVariable Long id, @RequestBody Decision d) {
        return service.approve(id, d.remarks());
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("isAuthenticated()")
    public RecruitmentService.AdvertDto returnForCorrection(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, VacancyAdvert.Status.RETURNED, d.remarks());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")
    public RecruitmentService.AdvertDto reject(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, VacancyAdvert.Status.REJECTED, d.remarks());
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto publish(@PathVariable Long id) {
        return service.publish(id);
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.AdvertDto close(@PathVariable Long id, @RequestBody Reason r) {
        return service.close(id, r.reason());
    }

    // ---- applications ----------------------------------------------------------------------------------------------------

    @GetMapping("/{id}/applications")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public List<RecruitmentService.ApplicationDto> applications(@PathVariable Long id) {
        return service.applications(id);
    }

    @GetMapping("/{id}/applications.csv")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE') and hasAuthority('EXPORT')")
    public ResponseEntity<byte[]> applicationsCsv(@PathVariable Long id) {
        RecruitmentService.AdvertDto a = service.get(id);
        return Csv.file(a.advertNo() + "-applications.csv",
                List.of("Application no", "Advert", "Vacancies", "Name", "NIC", "Date of birth", "Gender", "Email", "Telephone", "Received", "Status", "Note"),
                service.applications(id).stream().<List<?>>map(x -> Arrays.asList(x.applicationNo(), a.advertNo(),
                        a.vacancies().stream().map(RecruitmentService.VacancyRef::vacancyNo).collect(java.util.stream.Collectors.joining(" ")), x.fullName(),
                        x.nic(), x.dateOfBirth(), x.gender(), x.email(), x.phone(), x.submittedAt(), x.status(), x.statusNote())).toList());
    }

    @GetMapping("/{id}/applications/{applicationId}/cv/{fileId}")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public ResponseEntity<byte[]> cv(@PathVariable Long id, @PathVariable Long applicationId, @PathVariable Long fileId) {
        return service.cv(id, applicationId, fileId);
    }

    @PostMapping("/{id}/applications/{applicationId}/status")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public RecruitmentService.ApplicationDto status(@PathVariable Long id, @PathVariable Long applicationId, @RequestBody StatusInput in) {
        return service.setStatus(id, applicationId, in.status(), in.note(), in.version());
    }
}
