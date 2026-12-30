package lk.gov.ciaboc.hrms.vacancy;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The vacancy register and its alert settings. */
@RestController
@RequestMapping("/api/vacancies")
@RequiredArgsConstructor
@PreAuthorize("hasAnyAuthority('RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'VACANCY_CONFIGURE', 'AUDIT_VIEW')")
public class VacancyController {

    private final VacancyService service;

    public record RecipientInput(AlertRecipient.Kind kind, String value) {}

    @GetMapping
    public List<VacancyService.VacancyDto> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public VacancyService.Detail get(@PathVariable Long id) {
        return service.get(id);
    }

    /** Brings the register up to date now, instead of waiting for the next run. */
    @PostMapping("/refresh")
    @PreAuthorize("hasAnyAuthority('RECRUITMENT_MANAGE', 'VACANCY_CONFIGURE')")
    public VacancyService.SyncResult refresh() {
        return service.sync();
    }

    @GetMapping("/settings")
    public VacancyService.SettingsDto settings() {
        return service.settingsView();
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('VACANCY_CONFIGURE')")
    public VacancyService.SettingsDto updateSettings(@RequestBody VacancyService.SettingsInput in) {
        return service.updateSettings(in);
    }

    @PostMapping("/settings/recipients")
    @PreAuthorize("hasAuthority('VACANCY_CONFIGURE')")
    public VacancyService.SettingsDto addRecipient(@RequestBody RecipientInput in) {
        return service.addRecipient(in.kind(), in.value());
    }

    @DeleteMapping("/settings/recipients/{id}")
    @PreAuthorize("hasAuthority('VACANCY_CONFIGURE')")
    public VacancyService.SettingsDto removeRecipient(@PathVariable Long id) {
        return service.removeRecipient(id);
    }

    @PostMapping("/deliveries/{id}/retry")
    @PreAuthorize("hasAuthority('VACANCY_CONFIGURE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retry(@PathVariable Long id) {
        service.retry(id);
    }
}
