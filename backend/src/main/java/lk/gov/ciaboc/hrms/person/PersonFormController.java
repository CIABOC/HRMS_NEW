package lk.gov.ciaboc.hrms.person;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The personal data sheet form and the document checklist. Read by whoever keeps files; changed by administrators. */
@RestController
@RequestMapping("/api/person-form")
@RequiredArgsConstructor
public class PersonFormController {

    private final PersonFormService service;

    @GetMapping
    @PreAuthorize("hasAuthority('PERSON_VIEW') or hasAuthority('PERSON_FORM_ADMIN')")
    public List<PersonFormService.SectionDto> form() {
        return service.form();
    }

    @GetMapping("/document-types")
    @PreAuthorize("hasAuthority('PERSON_VIEW') or hasAuthority('PERSON_FORM_ADMIN')")
    public List<PersonFormService.DocumentTypeDto> documentTypes() {
        return service.documentTypes();
    }

    @PostMapping("/sections")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void createSection(@RequestBody PersonFormService.SectionInput in) {
        service.createSection(in);
    }

    @PutMapping("/sections/{id}")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void updateSection(@PathVariable Long id, @RequestBody PersonFormService.SectionInput in) {
        service.updateSection(id, in);
    }

    @PostMapping("/fields")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void createField(@RequestBody PersonFormService.FieldInput in) {
        service.createField(in);
    }

    @PutMapping("/fields/{id}")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void updateField(@PathVariable Long id, @RequestBody PersonFormService.FieldInput in) {
        service.updateField(id, in);
    }

    @PostMapping("/document-types")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void createDocumentType(@RequestBody PersonFormService.DocumentTypeInput in) {
        service.createDocumentType(in);
    }

    @PutMapping("/document-types/{id}")
    @PreAuthorize("hasAuthority('PERSON_FORM_ADMIN')")
    public void updateDocumentType(@PathVariable Long id, @RequestBody PersonFormService.DocumentTypeInput in) {
        service.updateDocumentType(id, in);
    }
}
