package lk.gov.ciaboc.hrms.recruitment;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** The register of schemes of recruitment. */
@RestController
@RequestMapping("/api/recruitment/schemes")
@RequiredArgsConstructor
public class SchemeController {

    private final SchemeService service;

    public record SchemeInput(String title, Long designationId, Long gradeId, String referenceNo, String approvingBody, LocalDate effectiveFrom,
            String summary) {
        SchemeService.Input toInput() {
            return new SchemeService.Input(title, designationId, gradeId, referenceNo, approvingBody, effectiveFrom, summary);
        }
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'AUDIT_VIEW')")
    public List<SchemeService.SchemeDto> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()") // approvers named in the workflow may see the scheme they decide
    public SchemeService.SchemeDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public SchemeService.SchemeDto create(@RequestBody SchemeInput in) {
        return service.create(in.toInput());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public SchemeService.SchemeDto update(@PathVariable Long id, @RequestBody SchemeInput in) {
        return service.update(id, in.toInput());
    }

    @PostMapping("/{id}/discard")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public SchemeService.SchemeDto discard(@PathVariable Long id, @RequestBody(required = false) RecruitmentController.Reason r) {
        return service.discard(id, r == null ? null : r.reason());
    }

    @PostMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void attach(@PathVariable Long id, @RequestParam MultipartFile file) throws IOException {
        service.attach(id, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/{id}/documents/{fileId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> download(@PathVariable Long id, @PathVariable Long fileId) {
        return service.download(id, fileId);
    }

    @DeleteMapping("/{id}/documents/{fileId}")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void detach(@PathVariable Long id, @PathVariable Long fileId) {
        service.detach(id, fileId);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('RECRUITMENT_MANAGE')")
    public SchemeService.SchemeDto submit(@PathVariable Long id) {
        return service.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()") // who may decide is the workflow's business
    public SchemeService.SchemeDto approve(@PathVariable Long id, @RequestBody RecruitmentController.Decision d) {
        return service.approve(id, d.remarks());
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("isAuthenticated()")
    public SchemeService.SchemeDto returnForCorrection(@PathVariable Long id, @RequestBody RecruitmentController.Decision d) {
        return service.refuse(id, SchemeOfRecruitment.Status.RETURNED, d.remarks());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")
    public SchemeService.SchemeDto reject(@PathVariable Long id, @RequestBody RecruitmentController.Decision d) {
        return service.refuse(id, SchemeOfRecruitment.Status.REJECTED, d.remarks());
    }
}
