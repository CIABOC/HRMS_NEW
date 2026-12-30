package lk.gov.ciaboc.hrms.workflow;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.AppUserRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The approval workflow engine (SRS 3.22). A module starts an instance when a request is submitted and asks the engine
 * to record each decision; the engine says when the last stage has approved, and the module then applies the change.
 * Stages run in order, steps of a stage in parallel. The configuration a request started with stays with it (BR-12).
 */
@Service
@RequiredArgsConstructor
public class WorkflowService {

    private static final String ENTITY = "Workflow";

    /** Who may follow a process's requests without taking part in them. Processes not listed are visible to participants only. */
    private static final Map<String, Permission> VIEWERS = Map.of(
            "STRUCTURE_CHANGE", Permission.ORG_VIEW,
            "CADRE_REQUEST", Permission.ORG_VIEW,
            "VACANCY_ADVERT", Permission.RECRUITMENT_MANAGE,
            "SCHEME_OF_RECRUITMENT", Permission.RECRUITMENT_MANAGE);

    private final WorkflowProcessRepository processes;
    private final WorkflowVersionRepository versions;
    private final WorkflowStepRepository steps;
    private final WorkflowInstanceRepository instances;
    private final WorkflowTaskRepository tasks;
    private final AppUserRepository users;
    private final Approvers approvers;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    // ---- starting and deciding -------------------------------------------------------------------------------------------

    public record Start(String process, Long subjectId, String subjectRef, String title, Long unitId, Map<String, Object> attributes,
            String preparedBy) {}

    /** Starts approval of a submitted request with the configuration in force today. */
    @Transactional
    public WorkflowInstance start(Start in) {
        WorkflowProcess p = process(in.process());
        if (instances.findByProcessCodeAndSubjectIdAndStatus(p.getCode(), in.subjectId(), WorkflowInstance.Status.ACTIVE).isPresent()) {
            throw new BusinessException(in.subjectRef() + " is already waiting for approval.");
        }
        WorkflowVersion v = versions.inForce(p.getCode(), LocalDate.now(clock))
                .orElseThrow(() -> new BusinessException("No approval workflow is in force for " + p.getName() + ". Ask the workflow administrator to publish one."));
        WorkflowInstance i = new WorkflowInstance();
        i.setProcessCode(p.getCode());
        i.setVersionId(v.getId());
        i.setSubjectId(in.subjectId());
        i.setSubjectRef(in.subjectRef());
        i.setTitle(trim(in.title(), 300));
        i.setUnitId(in.unitId());
        i.setAttributes(in.attributes() == null ? new HashMap<>() : new HashMap<>(in.attributes()));
        i.setStatus(WorkflowInstance.Status.ACTIVE);
        i.setStartedBy(CurrentUser.name());
        i.setPreparedBy(in.preparedBy());
        instances.save(i);
        List<WorkflowTask> opened = openStageAfter(i, 0);
        if (opened.isEmpty()) {
            throw new BusinessException("None of the approval stages for " + p.getName() + " applies to this request. Ask the workflow administrator to check the workflow.");
        }
        instances.flush();
        audit.record("WORKFLOW_START", ENTITY, i.getId(), in.subjectRef() + " sent for approval (" + p.getName() + ", workflow version "
                + v.getVersionNo() + ")");
        announce(i, opened);
        return i;
    }

    /** Records the current user's approval. Returns true when that completed the last stage, so the module applies the change. */
    @Transactional
    public boolean approve(String process, Long subjectId, String remarks) {
        WorkflowInstance i = activeForUpdate(process, subjectId);
        Mine m = mine(i);
        decide(m, WorkflowTask.Status.APPROVED, remarks);
        int stage = i.getCurrentStage();
        boolean stageDone = m.all().stream().noneMatch(t -> t.getStageNo() == stage && t.getStatus() == WorkflowTask.Status.PENDING);
        String acting = m.actingFor() == null ? "" : " for " + m.actingFor();
        if (!stageDone) {
            audit.record("WORKFLOW_APPROVE", ENTITY, i.getId(), CurrentUser.name() + acting + " approved " + m.step().getName() + " of " + i.getSubjectRef()
                    + "; others in stage " + stage + " still to decide", trim(remarks, 2000), null);
            return false;
        }
        List<WorkflowTask> next = openStageAfter(i, stage);
        if (!next.isEmpty()) {
            audit.record("WORKFLOW_APPROVE", ENTITY, i.getId(), CurrentUser.name() + acting + " approved stage " + stage + " of " + i.getSubjectRef()
                    + "; now at stage " + i.getCurrentStage(), trim(remarks, 2000), null);
            announce(i, next);
            return false;
        }
        finish(i, WorkflowInstance.Status.APPROVED);
        audit.record("WORKFLOW_APPROVE", ENTITY, i.getId(), CurrentUser.name() + acting + " gave the final approval of " + i.getSubjectRef(),
                trim(remarks, 2000), null);
        notifications.send(preparers(i), i.getSubjectRef() + " was approved: " + i.getTitle(), link(i));
        return true;
    }

    /** Returns the request for correction or rejects it. Either ends this approval round. */
    @Transactional
    public void refuse(String process, Long subjectId, WorkflowInstance.Status outcome, String remarks) {
        if (outcome != WorkflowInstance.Status.RETURNED && outcome != WorkflowInstance.Status.REJECTED) throw new IllegalArgumentException(outcome.name());
        if (trim(remarks, 2000) == null) throw new BusinessException("Enter remarks that explain the decision.");
        WorkflowInstance i = activeForUpdate(process, subjectId);
        Mine m = mine(i);
        decide(m, outcome == WorkflowInstance.Status.RETURNED ? WorkflowTask.Status.RETURNED : WorkflowTask.Status.REJECTED, remarks);
        m.all().stream().filter(t -> t.getStatus() == WorkflowTask.Status.PENDING).forEach(t -> t.setStatus(WorkflowTask.Status.CANCELLED));
        finish(i, outcome);
        String verb = outcome == WorkflowInstance.Status.RETURNED ? "returned for correction" : "rejected";
        audit.record(outcome == WorkflowInstance.Status.RETURNED ? "WORKFLOW_RETURN" : "WORKFLOW_REJECT", ENTITY, i.getId(),
                CurrentUser.name() + (m.actingFor() == null ? "" : " for " + m.actingFor()) + " " + verb + " " + i.getSubjectRef() + " at stage "
                        + m.task().getStageNo(), remarks.strip(), null);
        notifications.send(preparers(i), i.getSubjectRef() + " was " + verb + ": " + i.getTitle(), link(i));
    }

    /** Hands a waiting task to a named person, who alone can then decide it. Approvers of the task and workflow administrators may forward. */
    @Transactional
    public void forward(Long taskId, String toUsername, String remarks) {
        WorkflowTask t = tasks.findById(taskId).orElseThrow(() -> new NotFoundException("Approval task", taskId));
        WorkflowInstance i = instances.findById(t.getInstanceId()).orElseThrow();
        i = activeForUpdate(i.getProcessCode(), i.getSubjectId());
        if (t.getStatus() != WorkflowTask.Status.PENDING) throw new BusinessException("This task has been decided already.");
        WorkflowStep step = steps.findById(t.getStepId()).orElseThrow();
        String authority = approvers.authorityOfCurrentUser(step, t, i);
        if (authority == null && !CurrentUser.has(Permission.WORKFLOW_ADMIN)) {
            throw new OutOfScopeException("Only an approver of this task or a workflow administrator can forward it.");
        }
        if (trim(remarks, 2000) == null) throw new BusinessException("Enter why the task is forwarded.");
        AppUser to = users.findByUsernameIgnoreCase(toUsername == null ? "" : toUsername.strip()).filter(AppUser::isActive)
                .orElseThrow(() -> new BusinessException("Choose an active user to forward the task to."));
        if (Approvers.prepared(to.getUsername(), i)) throw new BusinessException(to.getUsername() + " prepared this request, so they cannot decide it.");
        if (to.getUsername().equalsIgnoreCase(CurrentUser.name())) throw new BusinessException("Choose someone other than yourself.");
        t.setStatus(WorkflowTask.Status.FORWARDED);
        t.setDecidedBy(CurrentUser.name());
        t.setActingFor(authority == null || authority.isEmpty() ? null : authority);
        t.setDecidedAt(Instant.now(clock));
        t.setRemarks(remarks.strip());
        WorkflowTask n = new WorkflowTask();
        n.setInstanceId(i.getId());
        n.setStepId(t.getStepId());
        n.setStageNo(t.getStageNo());
        n.setAssignedUser(to.getUsername());
        n.setForwardedFrom(t.getId());
        tasks.save(n);
        audit.record("WORKFLOW_FORWARD", ENTITY, i.getId(), CurrentUser.name() + " forwarded " + step.getName() + " of " + i.getSubjectRef() + " to "
                + to.getUsername(), remarks.strip(), null);
        notifications.send(List.of(to.getUsername()), "Forwarded to you for approval: " + i.getSubjectRef() + " " + i.getTitle(), link(i));
    }

    // ---- what users see -----------------------------------------------------------------------------------------------

    public record TaskView(Long id, int stageNo, String step, String approver, String assignedUser, WorkflowTask.Status status,
            String decidedBy, String actingFor, Instant decidedAt, String remarks, List<String> waitingFor) {}

    /** DONE, CURRENT, UPCOMING, SKIPPED (its conditions do not apply), or NOT_REACHED (the round ended before it). */
    public record StageView(int stageNo, List<String> steps, String state) {}

    public record RoundView(Long id, int versionNo, WorkflowInstance.Status status, Integer currentStage, String startedBy, Instant startedAt,
            Instant finishedAt, List<StageView> stages, List<TaskView> tasks) {}

    /** canAct: the user can decide now; actingFor: whose authority they would use; canForward: they may hand the task on. */
    public record Status(boolean canAct, Long taskId, String actingFor, boolean canForward, String note, List<RoundView> rounds) {}

    @Transactional(readOnly = true)
    public Status status(String process, Long subjectId) {
        process(process);
        List<WorkflowInstance> list = instances.findByProcessCodeAndSubjectIdOrderByIdDesc(process, subjectId);
        requireVisible(process, list);
        boolean canAct = false;
        Long taskId = null;
        String acting = null;
        String note = null;
        boolean canForward = false;
        WorkflowInstance active = list.stream().filter(x -> x.getStatus() == WorkflowInstance.Status.ACTIVE).findFirst().orElse(null);
        if (active != null) {
            try {
                Mine m = mine(active);
                canAct = true;
                taskId = m.task().getId();
                acting = m.actingFor();
                canForward = true;
            } catch (BusinessException | OutOfScopeException e) {
                note = e.getMessage();
                if (CurrentUser.has(Permission.WORKFLOW_ADMIN)) {
                    canForward = true;
                    taskId = tasks.findByInstanceIdOrderByIdAsc(active.getId()).stream().filter(t -> t.getStatus() == WorkflowTask.Status.PENDING)
                            .map(WorkflowTask::getId).findFirst().orElse(null);
                }
            }
        }
        Map<Long, WorkflowVersion> versionOf = versions.findAllById(list.stream().map(WorkflowInstance::getVersionId).distinct().toList()).stream()
                .collect(Collectors.toMap(WorkflowVersion::getId, Function.identity()));
        return new Status(canAct, taskId, acting, canForward, note,
                list.stream().map(i -> round(i, versionOf.get(i.getVersionId()), i == active)).toList());
    }

    public record InboxItem(Long taskId, Long instanceId, String process, String processName, String link, Long subjectId, String subjectRef,
            String title, int stageNo, String step, String startedBy, Instant startedAt, Instant waitingSince, String actingFor) {}

    /** Tasks the signed-in user can decide now, oldest first. */
    @Transactional(readOnly = true)
    public List<InboxItem> inbox() {
        List<InboxItem> out = new ArrayList<>();
        Map<String, WorkflowProcess> byCode = processes.findAll().stream().collect(Collectors.toMap(WorkflowProcess::getCode, Function.identity()));
        for (WorkflowInstance i : instances.findByStatusOrderByStartedAtAsc(WorkflowInstance.Status.ACTIVE)) {
            Mine m;
            try {
                m = mine(i);
            } catch (BusinessException | OutOfScopeException e) {
                continue;
            }
            WorkflowProcess p = byCode.get(i.getProcessCode());
            out.add(new InboxItem(m.task().getId(), i.getId(), p.getCode(), p.getName(), p.linkTo(i.getSubjectId()), i.getSubjectId(), i.getSubjectRef(),
                    i.getTitle(), m.task().getStageNo(), m.step().getName(), i.getStartedBy(), i.getStartedAt(), m.task().getCreatedAt(), m.actingFor()));
        }
        return out;
    }

    public record ActiveItem(Long instanceId, String processName, String link, String subjectRef, String title, String startedBy, Instant startedAt,
            Integer currentStage, List<TaskView> waiting) {}

    /** Every request waiting for approval, with who it waits for: for administrators and auditors to track backlogs. */
    @Transactional(readOnly = true)
    public List<ActiveItem> active() {
        Map<String, WorkflowProcess> byCode = processes.findAll().stream().collect(Collectors.toMap(WorkflowProcess::getCode, Function.identity()));
        List<ActiveItem> out = new ArrayList<>();
        for (WorkflowInstance i : instances.findByStatusOrderByStartedAtAsc(WorkflowInstance.Status.ACTIVE)) {
            Map<Long, WorkflowStep> stepOf = stepsOf(i.getVersionId());
            List<TaskView> waiting = tasks.findByInstanceIdOrderByIdAsc(i.getId()).stream().filter(t -> t.getStatus() == WorkflowTask.Status.PENDING)
                    .map(t -> view(t, stepOf.get(t.getStepId()), i, true)).toList();
            WorkflowProcess p = byCode.get(i.getProcessCode());
            out.add(new ActiveItem(i.getId(), p.getName(), p.linkTo(i.getSubjectId()), i.getSubjectRef(), i.getTitle(), i.getStartedBy(), i.getStartedAt(),
                    i.getCurrentStage(), waiting));
        }
        return out;
    }

    // ---- inner workings ---------------------------------------------------------------------------------------------------

    /** The task the signed-in user would decide, with all tasks of the instance (changes to them are saved with the transaction). */
    private record Mine(WorkflowTask task, WorkflowStep step, String actingFor, List<WorkflowTask> all) {}

    private Mine mine(WorkflowInstance i) {
        String me = CurrentUser.name();
        if (Approvers.prepared(me, i)) throw new BusinessException("You prepared this request yourself, so someone else must decide on it.");
        List<WorkflowTask> all = tasks.findByInstanceIdOrderByIdAsc(i.getId());
        Map<Long, WorkflowStep> stepOf = stepsOf(i.getVersionId());
        int stage = i.getCurrentStage();
        boolean decidedThisStage = all.stream().anyMatch(t -> t.getStageNo() == stage && t.getStatus() == WorkflowTask.Status.APPROVED
                && (me.equalsIgnoreCase(t.getDecidedBy())));
        for (WorkflowTask t : all) {
            if (t.getStageNo() != stage || t.getStatus() != WorkflowTask.Status.PENDING) continue;
            String authority = approvers.authorityOfCurrentUser(stepOf.get(t.getStepId()), t, i);
            if (authority == null) continue;
            if (decidedThisStage) throw new BusinessException("You have already approved this stage. Another approver must decide the rest of it.");
            return new Mine(t, stepOf.get(t.getStepId()), authority.isEmpty() ? null : authority, all);
        }
        throw new OutOfScopeException("You are not an approver for the current stage of " + i.getSubjectRef() + ".");
    }

    private void decide(Mine m, WorkflowTask.Status status, String remarks) {
        WorkflowTask t = m.task();
        t.setStatus(status);
        t.setDecidedBy(CurrentUser.name());
        t.setActingFor(m.actingFor());
        t.setDecidedAt(Instant.now(clock));
        t.setRemarks(trim(remarks, 2000));
    }

    private void finish(WorkflowInstance i, WorkflowInstance.Status outcome) {
        i.setStatus(outcome);
        i.setCurrentStage(null);
        i.setFinishedAt(Instant.now(clock));
    }

    /** Opens the first stage after the given one that has a step whose condition the request meets. Empty if there is none. */
    private List<WorkflowTask> openStageAfter(WorkflowInstance i, int after) {
        TreeMap<Integer, List<WorkflowStep>> byStage = new TreeMap<>();
        steps.findByVersionIdOrderByStageNoAscIdAsc(i.getVersionId()).stream().filter(s -> s.getStageNo() > after && applies(s, i.getAttributes()))
                .forEach(s -> byStage.computeIfAbsent(s.getStageNo(), k -> new ArrayList<>()).add(s));
        if (byStage.isEmpty()) return List.of();
        Map.Entry<Integer, List<WorkflowStep>> first = byStage.firstEntry();
        i.setCurrentStage(first.getKey());
        List<WorkflowTask> out = new ArrayList<>();
        for (WorkflowStep s : first.getValue()) {
            WorkflowTask t = new WorkflowTask();
            t.setInstanceId(i.getId());
            t.setStepId(s.getId());
            t.setStageNo(s.getStageNo());
            out.add(tasks.save(t));
        }
        return out;
    }

    /** Whether a step's condition holds for the request's facts. Numbers compare as numbers, everything else as text. */
    static boolean applies(WorkflowStep s, Map<String, Object> attributes) {
        if (s.getConditionAttr() == null) return true;
        Object raw = attributes == null ? null : attributes.get(s.getConditionAttr());
        if (raw == null) return false;
        String a = String.valueOf(raw).strip();
        String b = s.getConditionValue().strip();
        BigDecimal x = number(a);
        BigDecimal y = number(b);
        int cmp = x != null && y != null ? x.compareTo(y) : a.compareToIgnoreCase(b);
        return switch (s.getConditionOp()) {
            case "=" -> cmp == 0;
            case "!=" -> cmp != 0;
            case "<" -> cmp < 0;
            case "<=" -> cmp <= 0;
            case ">" -> cmp > 0;
            case ">=" -> cmp >= 0;
            default -> false;
        };
    }

    private void announce(WorkflowInstance i, List<WorkflowTask> opened) {
        Map<Long, WorkflowStep> stepOf = stepsOf(i.getVersionId());
        Set<String> who = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        opened.forEach(t -> who.addAll(approvers.eligible(stepOf.get(t.getStepId()), t, i)));
        notifications.send(who, "Waiting for your approval: " + i.getSubjectRef() + " " + i.getTitle(), link(i));
    }

    private RoundView round(WorkflowInstance i, WorkflowVersion v, boolean active) {
        List<WorkflowStep> all = steps.findByVersionIdOrderByStageNoAscIdAsc(i.getVersionId());
        Map<Long, WorkflowStep> stepOf = all.stream().collect(Collectors.toMap(WorkflowStep::getId, Function.identity()));
        List<WorkflowTask> list = tasks.findByInstanceIdOrderByIdAsc(i.getId());
        Set<Integer> reached = list.stream().map(WorkflowTask::getStageNo).collect(Collectors.toSet());
        TreeMap<Integer, List<WorkflowStep>> byStage = new TreeMap<>();
        all.forEach(s -> byStage.computeIfAbsent(s.getStageNo(), k -> new ArrayList<>()).add(s));
        List<StageView> stages = new ArrayList<>();
        byStage.forEach((no, ss) -> {
            boolean applicable = ss.stream().anyMatch(s -> applies(s, i.getAttributes()));
            String state;
            if (!applicable) state = "SKIPPED";
            else if (active && Objects.equals(i.getCurrentStage(), no)) state = "CURRENT";
            else if (reached.contains(no)) state = "DONE";
            else state = active ? "UPCOMING" : "NOT_REACHED";
            stages.add(new StageView(no, ss.stream().map(WorkflowStep::getName).toList(), state));
        });
        return new RoundView(i.getId(), v == null ? 0 : v.getVersionNo(), i.getStatus(), i.getCurrentStage(), i.getStartedBy(), i.getStartedAt(),
                i.getFinishedAt(), stages, list.stream().map(t -> view(t, stepOf.get(t.getStepId()), i, active)).toList());
    }

    private TaskView view(WorkflowTask t, WorkflowStep s, WorkflowInstance i, boolean withWaiting) {
        List<String> waiting = withWaiting && t.getStatus() == WorkflowTask.Status.PENDING ? approvers.eligible(s, t, i) : List.of();
        return new TaskView(t.getId(), t.getStageNo(), s.getName(), describe(s), t.getAssignedUser(), t.getStatus(), t.getDecidedBy(),
                t.getActingFor(), t.getDecidedAt(), t.getRemarks(), waiting);
    }

    /** A plain description of who approves a step. */
    static String describe(WorkflowStep s) {
        String who = switch (s.getApproverType()) {
            case PERMISSION -> "Anyone allowed to: " + Permission.valueOf(s.getApproverValue()).description();
            case ROLE -> "Holders of the role " + s.getApproverValue();
            case DESIGNATION -> "The holder or acting holder of a " + s.getApproverValue() + " post";
            case USER -> "User " + s.getApproverValue();
        };
        if (s.getUnitRule() == WorkflowStep.UnitRule.SUBJECT_UNIT) who += ", responsible for the unit concerned";
        if (s.getConditionAttr() != null) who += " (only when " + s.getConditionAttr() + " " + s.getConditionOp() + " " + s.getConditionValue() + ")";
        return who;
    }

    private void requireVisible(String process, List<WorkflowInstance> list) {
        Permission viewer = VIEWERS.get(process);
        if (viewer != null && CurrentUser.has(viewer)) return;
        if (CurrentUser.has(Permission.WORKFLOW_ADMIN) || CurrentUser.has(Permission.AUDIT_VIEW)) return;
        String me = CurrentUser.name();
        for (WorkflowInstance i : list) {
            if (Approvers.prepared(me, i)) return;
            List<WorkflowTask> ts = tasks.findByInstanceIdOrderByIdAsc(i.getId());
            if (ts.stream().anyMatch(t -> me.equalsIgnoreCase(t.getDecidedBy()) || me.equalsIgnoreCase(t.getAssignedUser()))) return;
            if (i.getStatus() == WorkflowInstance.Status.ACTIVE) {
                try {
                    mine(i);
                    return;
                } catch (BusinessException | OutOfScopeException ignored) {
                    // not an approver
                }
            }
        }
        throw new OutOfScopeException("You do not take part in the approval of this request.");
    }

    private WorkflowInstance activeForUpdate(String process, Long subjectId) {
        return instances.activeForUpdate(process, subjectId).orElseThrow(() -> new BusinessException("This request is not waiting for approval."));
    }

    private Map<Long, WorkflowStep> stepsOf(Long versionId) {
        return steps.findByVersionIdOrderByStageNoAscIdAsc(versionId).stream().collect(Collectors.toMap(WorkflowStep::getId, Function.identity()));
    }

    private WorkflowProcess process(String code) {
        return processes.findById(code).orElseThrow(() -> new NotFoundException("Workflow process", null));
    }

    private String link(WorkflowInstance i) {
        return process(i.getProcessCode()).linkTo(i.getSubjectId());
    }

    private static List<String> preparers(WorkflowInstance i) {
        return i.getPreparedBy() == null ? List.of(i.getStartedBy()) : List.of(i.getStartedBy(), i.getPreparedBy());
    }

    private static BigDecimal number(String s) {
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.strip();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
