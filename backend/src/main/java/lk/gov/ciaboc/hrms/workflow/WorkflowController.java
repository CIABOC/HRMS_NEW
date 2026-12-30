package lk.gov.ciaboc.hrms.workflow;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Approval tasks, request status, workflow configuration and delegations (SRS 3.22). */
@RestController
@RequestMapping("/api/workflow")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowService engine;
    private final WorkflowConfigService config;

    @GetMapping("/tasks")
    public List<WorkflowService.InboxItem> inbox() {
        return engine.inbox();
    }

    @GetMapping("/status")
    public WorkflowService.Status status(@RequestParam String process, @RequestParam Long subjectId) {
        return engine.status(process, subjectId);
    }

    public record ForwardInput(@Size(max = 80) String to, @Size(max = 2000) String remarks) {}

    @PostMapping("/tasks/{id}/forward")
    public void forward(@PathVariable Long id, @Valid @RequestBody ForwardInput in) {
        engine.forward(id, in.to(), in.remarks());
    }

    @GetMapping("/active")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN') or hasAuthority('AUDIT_VIEW')")
    public List<WorkflowService.ActiveItem> active() {
        return engine.active();
    }

    // ---- configuration ----------------------------------------------------------------------------------------------------

    @GetMapping("/processes")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public List<WorkflowConfigService.ProcessView> processes() {
        return config.processes();
    }

    @GetMapping("/versions/{id}")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public WorkflowConfigService.VersionView version(@PathVariable Long id) {
        return config.version(id);
    }

    @PostMapping("/processes/{code}/draft")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public Map<String, Long> draft(@PathVariable String code) {
        return Map.of("id", config.draft(code));
    }

    @PutMapping("/versions/{id}/steps")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public WorkflowConfigService.VersionView saveSteps(@PathVariable Long id, @RequestBody @Size(max = 100) List<WorkflowConfigService.StepInput> steps) {
        return config.saveSteps(id, steps);
    }

    public record PublishInput(LocalDate effectiveFrom, @Size(max = 2000) String note) {}

    @PostMapping("/versions/{id}/publish")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public WorkflowConfigService.VersionView publish(@PathVariable Long id, @Valid @RequestBody PublishInput in) {
        return config.publish(id, in.effectiveFrom(), in.note());
    }

    @DeleteMapping("/versions/{id}")
    @PreAuthorize("hasAuthority('WORKFLOW_ADMIN')")
    public void discard(@PathVariable Long id) {
        config.discard(id);
    }

    @GetMapping("/options")
    public WorkflowConfigService.Options options() {
        return config.options();
    }

    // ---- delegations -----------------------------------------------------------------------------------------------------

    @GetMapping("/delegations")
    public List<WorkflowConfigService.DelegationView> delegations() {
        return config.delegations();
    }

    @PostMapping("/delegations")
    public void delegate(@RequestBody WorkflowConfigService.DelegationInput in) {
        config.delegate(in);
    }

    @PostMapping("/delegations/{id}/revoke")
    public void revoke(@PathVariable Long id) {
        config.revoke(id);
    }
}
