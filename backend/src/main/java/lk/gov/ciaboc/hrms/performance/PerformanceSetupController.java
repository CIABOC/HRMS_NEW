package lk.gov.ciaboc.hrms.performance;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The configurable parts of performance management: KPIs, criteria, KPI sets, rules versions, periods and objectives. */
@RestController
@RequestMapping("/api/performance")
@RequiredArgsConstructor
public class PerformanceSetupController {

    private final PerformanceSetupService service;

    @GetMapping("/kpis")
    public List<Kpi> kpis() {
        return service.kpis();
    }

    @PostMapping("/kpis")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Kpi createKpi(@RequestBody PerformanceSetupService.KpiInput in) {
        return service.saveKpi(null, in);
    }

    @PutMapping("/kpis/{id}")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Kpi updateKpi(@PathVariable Long id, @RequestBody PerformanceSetupService.KpiInput in) {
        return service.saveKpi(id, in);
    }

    @GetMapping("/criteria")
    public List<Criterion> criteria() {
        return service.criteria();
    }

    @PostMapping("/criteria")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Criterion createCriterion(@RequestBody PerformanceSetupService.CriterionInput in) {
        return service.saveCriterion(null, in);
    }

    @PutMapping("/criteria/{id}")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Criterion updateCriterion(@PathVariable Long id, @RequestBody PerformanceSetupService.CriterionInput in) {
        return service.saveCriterion(id, in);
    }

    @GetMapping("/kpi-sets")
    public List<KpiSet> sets() {
        return service.sets();
    }

    @PostMapping("/kpi-sets")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public KpiSet createSet(@RequestBody PerformanceSetupService.SetInput in) {
        return service.saveSet(null, in);
    }

    @PutMapping("/kpi-sets/{id}")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public KpiSet updateSet(@PathVariable Long id, @RequestBody PerformanceSetupService.SetInput in) {
        return service.saveSet(id, in);
    }

    @GetMapping("/policies")
    public List<PolicyVersion> policies() {
        return service.policies();
    }

    @GetMapping("/policies/current")
    public PolicyVersion currentPolicy() {
        return service.policyOn(service.today());
    }

    public record DraftInput(PolicyConfig config, String note) {}

    @PutMapping("/policies/draft")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public PolicyVersion saveDraft(@RequestBody DraftInput in) {
        return service.saveDraft(in.config(), in.note());
    }

    @DeleteMapping("/policies/draft")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public void discardDraft() {
        service.discardDraft();
    }

    public record PublishInput(LocalDate effectiveFrom, String note) {}

    @PostMapping("/policies/draft/publish")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public PolicyVersion publish(@RequestBody PublishInput in) {
        return service.publish(in.effectiveFrom(), in.note());
    }

    @GetMapping("/periods")
    public List<Period> periods() {
        return service.periods();
    }

    @PostMapping("/periods")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Period createPeriod(@RequestBody PerformanceSetupService.PeriodInput in) {
        return service.savePeriod(null, in);
    }

    @PutMapping("/periods/{id}")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Period updatePeriod(@PathVariable Long id, @RequestBody PerformanceSetupService.PeriodInput in) {
        return service.savePeriod(id, in);
    }

    public record StatusInput(Period.Status status) {}

    @PostMapping("/periods/{id}/status")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Period periodStatus(@PathVariable Long id, @RequestBody StatusInput in) {
        return service.setPeriodStatus(id, in.status());
    }

    @GetMapping("/periods/{id}/objectives")
    public List<Objective> objectives(@PathVariable Long id) {
        return service.objectives(id);
    }

    @PostMapping("/periods/{id}/objectives")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Objective createObjective(@PathVariable Long id, @RequestBody PerformanceSetupService.ObjectiveInput in) {
        return service.saveObjective(id, null, in);
    }

    @PutMapping("/periods/{id}/objectives/{objectiveId}")
    @PreAuthorize("hasAuthority('PERFORMANCE_CONFIGURE')")
    public Objective updateObjective(@PathVariable Long id, @PathVariable Long objectiveId, @RequestBody PerformanceSetupService.ObjectiveInput in) {
        return service.saveObjective(id, objectiveId, in);
    }
}
