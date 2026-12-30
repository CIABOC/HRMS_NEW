package lk.gov.ciaboc.hrms.workflow;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Configuring approval paths and delegations (SRS 3.22). A process's path is changed by editing a draft version and
 * publishing it from a date; requests already under way keep the version they started with.
 */
@Service
@RequiredArgsConstructor
public class WorkflowConfigService {

    private static final Set<String> OPERATORS = Set.of("=", "!=", "<", "<=", ">", ">=");

    private final WorkflowProcessRepository processes;
    private final WorkflowVersionRepository versions;
    private final WorkflowStepRepository steps;
    private final WorkflowDelegationRepository delegations;
    private final AppUserRepository users;
    private final UserService userService;
    private final DesignationRepository designations;
    private final AuditService audit;
    private final Clock clock;

    // ---- processes and versions ---------------------------------------------------------------------------------------

    public record VersionInfo(Long id, int versionNo, WorkflowVersion.Status status, LocalDate effectiveFrom, String note, String createdBy,
            Instant createdAt, String publishedBy, Instant publishedAt, boolean inForce) {}

    public record ProcessView(String code, String name, String category, List<WorkflowProcess.Attribute> attributes, List<VersionInfo> versions) {}

    @Transactional(readOnly = true)
    public List<ProcessView> processes() {
        LocalDate today = LocalDate.now(clock);
        return processes.findAll(Sort.by("category", "name")).stream().map(p -> {
            Long inForce = versions.inForce(p.getCode(), today).map(WorkflowVersion::getId).orElse(null);
            return new ProcessView(p.getCode(), p.getName(), p.getCategory(), p.attributeList(),
                    versions.findByProcessCodeOrderByVersionNoDesc(p.getCode()).stream().map(v -> info(v, v.getId().equals(inForce))).toList());
        }).toList();
    }

    public record StepView(Long id, int stageNo, String name, WorkflowStep.ApproverType approverType, String approverValue,
            WorkflowStep.UnitRule unitRule, String conditionAttr, String conditionOp, String conditionValue, String description) {}

    public record VersionView(VersionInfo version, String processCode, List<StepView> steps) {}

    @Transactional(readOnly = true)
    public VersionView version(Long id) {
        WorkflowVersion v = versionOf(id);
        Long inForce = versions.inForce(v.getProcessCode(), LocalDate.now(clock)).map(WorkflowVersion::getId).orElse(null);
        return new VersionView(info(v, v.getId().equals(inForce)), v.getProcessCode(), steps.findByVersionIdOrderByStageNoAscIdAsc(id).stream()
                .map(s -> new StepView(s.getId(), s.getStageNo(), s.getName(), s.getApproverType(), s.getApproverValue(), s.getUnitRule(),
                        s.getConditionAttr(), s.getConditionOp(), s.getConditionValue(), WorkflowService.describe(s))).toList());
    }

    /** The draft of a process, starting one as a copy of the version in force if there is none. */
    @Transactional
    public Long draft(String processCode) {
        WorkflowProcess p = processes.findById(processCode).orElseThrow(() -> new NotFoundException("Workflow process", null));
        Optional<WorkflowVersion> existing = versions.findByProcessCodeAndStatus(p.getCode(), WorkflowVersion.Status.DRAFT);
        if (existing.isPresent()) return existing.get().getId();
        WorkflowVersion d = new WorkflowVersion();
        d.setProcessCode(p.getCode());
        d.setVersionNo(versions.lastNumber(p.getCode()) + 1);
        d.setStatus(WorkflowVersion.Status.DRAFT);
        d.setCreatedBy(CurrentUser.name());
        versions.saveAndFlush(d);
        versions.inForce(p.getCode(), LocalDate.now(clock)).ifPresent(from -> steps.findByVersionIdOrderByStageNoAscIdAsc(from.getId()).forEach(s -> {
            WorkflowStep c = copy(s);
            c.setVersionId(d.getId());
            steps.save(c);
        }));
        audit.record("CREATE", "WorkflowVersion", d.getId(), "Started draft version " + d.getVersionNo() + " of the " + p.getName() + " workflow");
        return d.getId();
    }

    public record StepInput(int stageNo, String name, WorkflowStep.ApproverType approverType, String approverValue, WorkflowStep.UnitRule unitRule,
            String conditionAttr, String conditionOp, String conditionValue) {}

    /** Replaces the steps of a draft. */
    @Transactional
    public VersionView saveSteps(Long versionId, List<StepInput> input) {
        WorkflowVersion v = draftOf(versionId);
        WorkflowProcess p = processes.findById(v.getProcessCode()).orElseThrow();
        List<WorkflowStep> list = new ArrayList<>();
        List<String> issues = new ArrayList<>();
        Set<String> attrs = p.attributeList().stream().map(WorkflowProcess.Attribute::name).collect(Collectors.toSet());
        int n = 0;
        for (StepInput in : input == null ? List.<StepInput>of() : input) {
            n++;
            String where = "Step " + n + ": ";
            WorkflowStep s = new WorkflowStep();
            s.setVersionId(v.getId());
            if (in.stageNo() < 1 || in.stageNo() > 50) issues.add(where + "the stage must be a number from 1 to 50.");
            s.setStageNo(in.stageNo());
            String name = trim(in.name(), 160);
            if (name == null) issues.add(where + "enter a name, such as \"Director's recommendation\".");
            s.setName(name);
            if (in.approverType() == null) {
                issues.add(where + "choose who approves.");
            } else {
                s.setApproverType(in.approverType());
                String value = approverValue(in.approverType(), in.approverValue());
                if (value == null && in.approverType() == WorkflowStep.ApproverType.ROLE) {
                    issues.add(where + "choose a role that someone has signed in with; the roles are defined in the SSO.");
                } else if (value == null) {
                    issues.add(where + "choose a valid " + in.approverType().name().toLowerCase() + ".");
                }
                s.setApproverValue(value);
            }
            s.setUnitRule(in.unitRule() == null ? WorkflowStep.UnitRule.ANY : in.unitRule());
            String attr = trim(in.conditionAttr(), 60);
            if (attr != null) {
                if (!attrs.contains(attr)) issues.add(where + "\"" + attr + "\" is not a fact this process provides.");
                if (in.conditionOp() == null || !OPERATORS.contains(in.conditionOp())) issues.add(where + "choose how the condition compares.");
                if (trim(in.conditionValue(), 200) == null) issues.add(where + "enter the value the condition compares with.");
                s.setConditionAttr(attr);
                s.setConditionOp(in.conditionOp());
                s.setConditionValue(trim(in.conditionValue(), 200));
            }
            list.add(s);
        }
        if (list.isEmpty()) issues.add("Add at least one approval step.");
        if (!issues.isEmpty()) throw new BusinessException(issues);
        steps.deleteByVersionId(v.getId());
        steps.flush();
        steps.saveAll(list);
        audit.record("UPDATE", "WorkflowVersion", v.getId(), "Changed the steps of draft version " + v.getVersionNo() + " of the " + p.getName() + " workflow",
                null, Map.of("steps", list.stream().map(s -> "Stage " + s.getStageNo() + ": " + s.getName() + " - " + WorkflowService.describe(s)).toList()));
        return version(v.getId());
    }

    @Transactional
    public VersionView publish(Long versionId, LocalDate effectiveFrom, String note) {
        WorkflowVersion v = draftOf(versionId);
        if (effectiveFrom == null) throw new BusinessException("Enter the date from which the workflow applies.");
        if (effectiveFrom.isBefore(LocalDate.now(clock))) throw new BusinessException("The workflow cannot apply from a date in the past.");
        if (steps.findByVersionIdOrderByStageNoAscIdAsc(v.getId()).isEmpty()) throw new BusinessException("Add at least one approval step before publishing.");
        v.setStatus(WorkflowVersion.Status.PUBLISHED);
        v.setEffectiveFrom(effectiveFrom);
        v.setNote(trim(note, 2000));
        v.setPublishedBy(CurrentUser.name());
        v.setPublishedAt(Instant.now(clock));
        versions.flush();
        audit.record("PUBLISH", "WorkflowVersion", v.getId(), "Published version " + v.getVersionNo() + " of the "
                + processes.findById(v.getProcessCode()).orElseThrow().getName() + " workflow, in force from " + effectiveFrom, v.getNote(), null);
        return version(v.getId());
    }

    /** A draft that was never published is not a record of anything, so it can be thrown away. */
    @Transactional
    public void discard(Long versionId) {
        WorkflowVersion v = draftOf(versionId);
        steps.deleteByVersionId(v.getId());
        versions.delete(v);
        audit.record("DISCARD", "WorkflowVersion", v.getId(), "Discarded draft version " + v.getVersionNo() + " of the " + v.getProcessCode() + " workflow");
    }

    // ---- choices for the forms --------------------------------------------------------------------------------------------

    public record Choice(String value, String label) {}

    public record Options(List<Choice> permissions, List<Choice> roles, List<Choice> designations, List<Choice> users, List<Choice> processes) {}

    @Transactional(readOnly = true)
    public Options options() {
        boolean admin = CurrentUser.has(Permission.WORKFLOW_ADMIN);
        return new Options(
                admin ? Arrays.stream(Permission.values()).map(p -> new Choice(p.name(), p.module() + " - " + p.description())).toList() : List.of(),
                admin ? userService.knownRoles().entrySet().stream().map(r -> new Choice(r.getKey(), r.getValue())).toList() : List.of(),
                admin ? designations.findAll(Sort.by("sortOrder", "nameEn")).stream().filter(Designation::isActive)
                        .map(d -> new Choice(d.getCode(), d.getNameEn())).toList() : List.of(),
                users.findAll(Sort.by("displayName")).stream().filter(AppUser::isActive).map(u -> new Choice(u.getUsername(), u.getDisplayName())).toList(),
                processes.findAll(Sort.by("name")).stream().map(p -> new Choice(p.getCode(), p.getName())).toList());
    }

    // ---- delegations ------------------------------------------------------------------------------------------------------

    public record DelegationView(Long id, String delegator, String delegate, String processCode, LocalDate validFrom, LocalDate lastDay, String reason,
            String createdBy, Instant createdAt, String revokedBy, Instant revokedAt, boolean inForce) {}

    /** The user's own delegations, given and received; workflow administrators see all of them. */
    @Transactional(readOnly = true)
    public List<DelegationView> delegations() {
        LocalDate today = LocalDate.now(clock);
        List<WorkflowDelegation> list = CurrentUser.has(Permission.WORKFLOW_ADMIN) ? delegations.findAllByOrderByValidFromDescIdDesc()
                : delegations.involving(CurrentUser.name());
        return list.stream().map(d -> new DelegationView(d.getId(), d.getDelegator(), d.getDelegate(), d.getProcessCode(), d.getValidFrom(), d.getValidTo(),
                d.getReason(), d.getCreatedBy(), d.getCreatedAt(), d.getRevokedBy(), d.getRevokedAt(), d.inForceOn(today))).toList();
    }

    public record DelegationInput(String delegator, String delegate, String processCode, LocalDate validFrom, LocalDate lastDay, String reason) {}

    /** Lets someone act on one's approvals for a period, for example while on leave. Administrators may record it for anyone. */
    @Transactional
    public void delegate(DelegationInput in) {
        String me = CurrentUser.name();
        String delegatorName = trim(in.delegator(), 80);
        if (delegatorName != null && !delegatorName.equalsIgnoreCase(me) && !CurrentUser.has(Permission.WORKFLOW_ADMIN)) {
            throw new OutOfScopeException("Only a workflow administrator can record a delegation for someone else.");
        }
        AppUser delegator = users.findByUsernameIgnoreCase(delegatorName == null ? me : delegatorName).filter(AppUser::isActive)
                .orElseThrow(() -> new BusinessException("Choose the person whose approvals are delegated."));
        AppUser delegate = users.findByUsernameIgnoreCase(in.delegate() == null ? "" : in.delegate().strip()).filter(AppUser::isActive)
                .orElseThrow(() -> new BusinessException("Choose an active user to act for you."));
        if (delegate.getId().equals(delegator.getId())) throw new BusinessException("A person cannot delegate to themselves.");
        if (in.validFrom() == null || in.lastDay() == null) throw new BusinessException("Enter the first and last day of the delegation.");
        if (in.validFrom().isBefore(LocalDate.now(clock))) throw new BusinessException("A delegation cannot start in the past.");
        if (in.lastDay().isBefore(in.validFrom())) throw new BusinessException("The last day cannot be before the first day.");
        if (in.lastDay().isAfter(in.validFrom().plusYears(1))) throw new BusinessException("A delegation can last at most one year.");
        String reason = trim(in.reason(), 2000);
        if (reason == null) throw new BusinessException("Enter the reason, such as leave or official travel.");
        String process = trim(in.processCode(), 40);
        if (process != null && processes.findById(process).isEmpty()) throw new BusinessException("Choose a valid process, or all processes.");
        WorkflowDelegation d = new WorkflowDelegation();
        d.setDelegator(delegator.getUsername());
        d.setDelegate(delegate.getUsername());
        d.setProcessCode(process);
        d.setValidFrom(in.validFrom());
        d.setValidTo(in.lastDay());
        d.setReason(reason);
        d.setCreatedBy(me);
        delegations.save(d);
        audit.record("DELEGATE", "WorkflowDelegation", d.getId(), delegator.getUsername() + " delegated " + (process == null ? "all approvals" : process + " approvals")
                + " to " + delegate.getUsername() + " from " + in.validFrom() + " to " + in.lastDay(), reason, null);
    }

    @Transactional
    public void revoke(Long id) {
        WorkflowDelegation d = delegations.findById(id).orElseThrow(() -> new NotFoundException("Delegation", id));
        if (!d.getDelegator().equalsIgnoreCase(CurrentUser.name()) && !CurrentUser.has(Permission.WORKFLOW_ADMIN)) {
            throw new OutOfScopeException("Only the person who delegated, or a workflow administrator, can end a delegation.");
        }
        if (d.getRevokedAt() != null) throw new BusinessException("This delegation has been ended already.");
        d.setRevokedBy(CurrentUser.name());
        d.setRevokedAt(Instant.now(clock));
        audit.record("REVOKE", "WorkflowDelegation", d.getId(), "Ended the delegation from " + d.getDelegator() + " to " + d.getDelegate());
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------------

    private String approverValue(WorkflowStep.ApproverType type, String raw) {
        String v = trim(raw, 80);
        if (v == null) return null;
        return switch (type) {
            case PERMISSION -> Arrays.stream(Permission.values()).map(Enum::name).filter(n -> n.equals(v)).findFirst().orElse(null);
            case ROLE -> userService.knownRoles().keySet().stream().filter(c -> c.equalsIgnoreCase(v)).findFirst().orElse(null);
            case DESIGNATION -> designations.findAll().stream().filter(d -> d.getCode().equalsIgnoreCase(v)).findFirst().map(Designation::getCode).orElse(null);
            case USER -> users.findByUsernameIgnoreCase(v).filter(AppUser::isActive).map(AppUser::getUsername).orElse(null);
        };
    }

    private WorkflowVersion versionOf(Long id) {
        return versions.findById(id).orElseThrow(() -> new NotFoundException("Workflow version", id));
    }

    private WorkflowVersion draftOf(Long id) {
        WorkflowVersion v = versionOf(id);
        if (v.getStatus() != WorkflowVersion.Status.DRAFT) {
            throw new BusinessException("Version " + v.getVersionNo() + " has been published, so it can no longer be changed. Start a new draft instead.");
        }
        return v;
    }

    private static VersionInfo info(WorkflowVersion v, boolean inForce) {
        return new VersionInfo(v.getId(), v.getVersionNo(), v.getStatus(), v.getEffectiveFrom(), v.getNote(), v.getCreatedBy(), v.getCreatedAt(),
                v.getPublishedBy(), v.getPublishedAt(), inForce);
    }

    private static WorkflowStep copy(WorkflowStep s) {
        WorkflowStep c = new WorkflowStep();
        c.setStageNo(s.getStageNo());
        c.setName(s.getName());
        c.setApproverType(s.getApproverType());
        c.setApproverValue(s.getApproverValue());
        c.setUnitRule(s.getUnitRule());
        c.setConditionAttr(s.getConditionAttr());
        c.setConditionOp(s.getConditionOp());
        c.setConditionValue(s.getConditionValue());
        return c;
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.strip();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
