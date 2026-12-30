package lk.gov.ciaboc.hrms.organization;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/org/change-sets")
@RequiredArgsConstructor
public class ChangeSetController {

    private final ChangeSetService service;
    private final AttachmentService attachments;

    public record Decision(@Size(max = 2000) String remarks) {}

    @GetMapping
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    public List<ChangeSetDto.Summary> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    public ChangeSetDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    public ChangeSetDto create(@RequestBody ChangeSetService.Details in) {
        return service.create(in);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    public ChangeSetDto update(@PathVariable Long id, @RequestBody ChangeSetService.Details in) {
        return service.update(id, in);
    }

    @PostMapping("/{id}/items")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    public ChangeSetDto addItems(@PathVariable Long id, @RequestBody @NotEmpty @Size(max = 500) List<ChangeSetService.ItemInput> items) {
        return service.addItems(id, items);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    public ChangeSetDto removeItem(@PathVariable Long id, @PathVariable Long itemId) {
        return service.removeItem(id, itemId);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    public ChangeSetDto submit(@PathVariable Long id) {
        return service.submit(id);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable Long id) {
        service.discard(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public ChangeSetDto approve(@PathVariable Long id, @RequestBody Decision d) {
        return service.approve(id, d.remarks());
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public ChangeSetDto returnForCorrection(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, RequestStatus.RETURNED, d.remarks());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('ORG_VIEW')") // who may decide is the workflow's business
    public ChangeSetDto reject(@PathVariable Long id, @RequestBody Decision d) {
        return service.refuse(id, RequestStatus.REJECTED, d.remarks());
    }

    @PostMapping("/{id}/attachments")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void attach(@PathVariable Long id, @RequestParam MultipartFile file) throws IOException {
        service.attach(id, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional
    public ResponseEntity<byte[]> download(@PathVariable Long id, @PathVariable Long attachmentId) {
        return attachments.download(attachments.find(Attachment.OwnerType.STRUCTURE_CHANGE, id, attachmentId));
    }

    @DeleteMapping("/{id}/attachments/{attachmentId}")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void detach(@PathVariable Long id, @PathVariable Long attachmentId) {
        service.detach(id, attachmentId);
    }
}
