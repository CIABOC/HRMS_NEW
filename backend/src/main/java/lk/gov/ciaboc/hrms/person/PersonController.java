package lk.gov.ciaboc.hrms.person;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Personal files of candidates, employees, former employees and dependants. */
@RestController
@RequestMapping("/api/people")
@RequiredArgsConstructor
public class PersonController {

    private final PersonService service;
    private final AttachmentService attachments;

    @GetMapping
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    public List<PersonService.Summary> list() {
        return service.list();
    }

    public record OpenInput(PersonService.Kind kind, @Size(max = 30) String employeeNo, @Size(max = 200) String appliedFor, FileData data,
            PersonFileVersion.Source source, @Size(max = 500) String note) {}

    @PostMapping
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public Map<String, Long> open(@Valid @RequestBody OpenInput in) {
        return Map.of("id", service.open(new PersonService.Opening(in.kind(), in.employeeNo(), in.appliedFor(), in.data(), in.source(), in.note())));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    public PersonService.Detail get(@PathVariable Long id) {
        return service.get(id);
    }

    public record SaveInput(FileData data, PersonFileVersion.Source source, @Size(max = 500) String note, int baseVersion) {}

    @PutMapping("/{id}/file")
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public Map<String, Integer> save(@PathVariable Long id, @Valid @RequestBody SaveInput in) {
        return Map.of("versionNo", service.save(id, in.data(), in.source(), in.note(), in.baseVersion()));
    }

    @GetMapping("/{id}/versions")
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    public List<PersonFileVersionRepository.Info> versions(@PathVariable Long id) {
        return service.history(id);
    }

    @GetMapping("/{id}/versions/{versionNo}")
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    public PersonService.VersionDto version(@PathVariable Long id, @PathVariable int versionNo) {
        return service.version(id, versionNo);
    }

    public record AppointInput(@Size(max = 30) String employeeNo) {}

    @PostMapping("/{id}/appoint")
    @PreAuthorize("hasAuthority('PERSON_EDIT') and hasAuthority('ESTABLISHMENT_EDIT')")
    public void appoint(@PathVariable Long id, @Valid @RequestBody AppointInput in) {
        service.appoint(id, in.employeeNo());
    }

    public record CandidateInput(Candidate.Status status, @Size(max = 200) String appliedFor) {}

    @PutMapping("/{id}/candidate")
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public void candidate(@PathVariable Long id, @Valid @RequestBody CandidateInput in) {
        service.updateCandidate(id, in.status(), in.appliedFor());
    }

    // ---- documents ---------------------------------------------------------------------------------------------------

    @GetMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    public List<PersonService.DocumentDto> documents(@PathVariable Long id) {
        return service.documents(id);
    }

    @PostMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public Map<String, Long> file(@PathVariable Long id, @RequestParam Long documentTypeId, @RequestParam(required = false) LocalDate documentDate,
            @RequestParam(required = false) String referenceNo, @RequestParam(required = false) String remarks, @RequestParam MultipartFile file) throws IOException {
        return Map.of("id", service.file(id, new PersonService.DocumentInput(documentTypeId, documentDate, referenceNo, remarks),
                file.getOriginalFilename(), file.getBytes()));
    }

    @PostMapping("/{id}/documents/{documentId}/files")
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public void addPage(@PathVariable Long id, @PathVariable Long documentId, @RequestParam MultipartFile file) throws IOException {
        service.addPage(id, documentId, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/{id}/documents/{documentId}/files/{fileId}")
    @PreAuthorize("hasAuthority('PERSON_VIEW')")
    @Transactional
    public ResponseEntity<byte[]> page(@PathVariable Long id, @PathVariable Long documentId, @PathVariable Long fileId) {
        return attachments.download(service.page(id, documentId, fileId));
    }

    public record VoidInput(@Size(max = 1000) String reason) {}

    /** Documents are never deleted: one filed by mistake is voided with a reason and stays on record. */
    @PostMapping("/{id}/documents/{documentId}/void")
    @PreAuthorize("hasAuthority('PERSON_EDIT')")
    public void voidDocument(@PathVariable Long id, @PathVariable Long documentId, @Valid @RequestBody VoidInput in) {
        service.voidDocument(id, documentId, in.reason());
    }
}
