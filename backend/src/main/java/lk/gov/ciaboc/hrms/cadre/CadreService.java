package lk.gov.ciaboc.hrms.cadre;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.*;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.masterdata.*;
import lk.gov.ciaboc.hrms.organization.StructureNames;
import lk.gov.ciaboc.hrms.organization.StructureRecords;
import lk.gov.ciaboc.hrms.organization.StructureState;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.workflow.WorkflowInstance;
import lk.gov.ciaboc.hrms.workflow.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cadre Change Requests (requirements 6.1 to 6.5). */
@Service
@RequiredArgsConstructor
public class CadreService {

    private static final String ENTITY = "Cadre change";

    private final CadreChangeRequestRepository requests;
    private final CadreLedger ledger;
    private final PostRepository posts;
    private final PostVersionRepository postVersions;
    private final PostOccupancyRepository occupancies;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final StructureRecords structure;
    private final StructureNames structureNames;
    private final AttachmentRepository attachments;
    private final AttachmentService attachmentService;
    private final AuditService audit;
    private final OfficialRecordLock lock;
    private final RequestNumbers numbers;
    private final Clock clock;
    private final AccessScope scope;
    private final WorkflowService workflow;

    /** The approval process of cadre change requests in the workflow engine. */
    public static final String PROCESS = "CADRE_REQUEST";

    public record Input(Long designationId, Long gradeId, Long unitId, int newCount, LocalDate effectiveDate, String approvingAuthority,
            String referenceNo, String reason, PostStatus reductionAction, String exceptionReason) {}

    /** The figures a change starts from, shown while the request is being written. */
    public record Baseline(int approved, long filled, int activePosts, int frozenPosts, String laterChange) {}

    public record RequestDto(Long id, String requestNo, Long designationId, Long gradeId, Long unitId, String line, int oldCount, int newCount,
            LocalDate effectiveDate, String approvingAuthority, String referenceNo, String reason, PostStatus reductionAction,
            String exceptionReason, RequestStatus status, String createdBy, Instant createdAt, String submittedBy, Instant submittedAt,
            String decidedBy, Instant decidedAt, String decisionRemarks, long filled, List<String> issues,
            List<AttachmentRepository.Info> attachments) {}

    // ---- reading -------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Baseline baseline(CadreLedger.Line line, LocalDate date) {
        List<PostVersion> all = ledger.posts(line);
        return new Baseline(ledger.approved(line), ledger.filledFrom(line, date),
                (int) all.stream().filter(p -> p.getStatus() == PostStatus.ACTIVE).count(),
                (int) all.stream().filter(p -> p.getStatus() == PostStatus.FROZEN).count(), ledger.laterChange(line, date).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<RequestDto> list() {
        StructureNames.Lookup names = structureNames.load();
        return requests.findAll(Sort.by(Sort.Direction.DESC, "id")).stream().map(r -> dto(r, names, false)).toList();
    }

    @Transactional(readOnly = true)
    public RequestDto get(Long id) {
        return dto(find(id), structureNames.load(), true);
    }

    private RequestDto dto(CadreChangeRequest r, StructureNames.Lookup names, boolean full) {
        boolean open = r.getStatus().editable() || r.getStatus() == RequestStatus.SUBMITTED;
        return new RequestDto(r.getId(), r.getRequestNo(), r.getDesignationId(), r.getGradeId(), r.getUnitId(),
                names.line(r.getDesignationId(), r.getGradeId(), r.getUnitId()), r.getOldCount(), r.getNewCount(), r.getEffectiveDate(),
                r.getApprovingAuthority(), r.getReferenceNo(), r.getReason(), r.getReductionAction(), r.getExceptionReason(), r.getStatus(),
                r.getCreatedBy(), r.getCreatedAt(), r.getSubmittedBy(), r.getSubmittedAt(), r.getDecidedBy(), r.getDecidedAt(),
                r.getDecisionRemarks(), full ? ledger.filledFrom(r.line(), r.getEffectiveDate()) : 0, full && open ? issues(r) : List.of(),
                full ? attachments.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.CADRE_REQUEST, r.getId()) : List.of());
    }

    // ---- writing a request ---------------------------------------------------------------------------------------

    @Transactional
    public RequestDto create(Input in) {
        CadreChangeRequest r = new CadreChangeRequest();
        r.setRequestNo(numbers.next("CCR"));
        r.setCreatedBy(CurrentUser.name());
        fill(r, in);
        requests.saveAndFlush(r);
        audit.record("CREATE", ENTITY, r.getId(), "Created " + summary(r));
        return get(r.getId());
    }

    @Transactional
    public RequestDto update(Long id, Input in) {
        CadreChangeRequest r = editable(id);
        fill(r, in);
        requests.flush();
        audit.record("UPDATE", ENTITY, id, "Updated " + summary(r));
        return get(id);
    }

    private void fill(CadreChangeRequest r, Input in) {
        scope.require(Permission.CADRE_EDIT, in.unitId(), "The unit of this cadre line");
        if (in.reductionAction() == PostStatus.ACTIVE) throw new BusinessException("Choose whether surplus posts are frozen or abolished.");
        r.setDesignationId(in.designationId());
        r.setGradeId(in.gradeId());
        r.setUnitId(in.unitId());
        r.setOldCount(ledger.approved(r.line()));
        r.setNewCount(in.newCount());
        r.setEffectiveDate(in.effectiveDate());
        r.setApprovingAuthority(in.approvingAuthority().trim());
        r.setReferenceNo(in.referenceNo().trim());
        r.setReason(trim(in.reason()));
        r.setReductionAction(in.reductionAction() == null ? PostStatus.FROZEN : in.reductionAction());
        r.setExceptionReason(trim(in.exceptionReason()));
        if (r.getOldCount() == r.getNewCount()) {
            throw new BusinessException("The approved cadre is already " + r.getNewCount() + ". Enter a different number.");
        }
        List<String> issues = issues(r);
        // The block below the filled number may be resolved later in the draft; everything else is wrong input now.
        issues.removeIf(i -> i.startsWith(BELOW_FILLED));
        if (!issues.isEmpty()) throw new BusinessException(issues);
    }

    @Transactional
    public void discard(Long id) {
        CadreChangeRequest r = editable(id);
        r.setStatus(RequestStatus.DISCARDED);
        audit.record("DISCARD", ENTITY, id, "Discarded " + r.getRequestNo());
    }

    @Transactional
    public void attach(Long id, String fileName, byte[] content) {
        CadreChangeRequest r = editable(id);
        attachmentService.store(Attachment.OwnerType.CADRE_REQUEST, id, r.getRequestNo(), fileName, content);
    }

    @Transactional
    public void detach(Long id, Long attachmentId) {
        editable(id);
        attachmentService.delete(attachmentService.find(Attachment.OwnerType.CADRE_REQUEST, id, attachmentId));
    }

    // ---- rules ---------------------------------------------------------------------------------------------------

    private static final String BELOW_FILLED = "The new number is below the filled posts";

    private List<String> issues(CadreChangeRequest r) {
        List<String> out = new ArrayList<>();
        CadreLedger.Line line = r.line();
        ledger.laterChange(line, r.getEffectiveDate()).ifPresent(d ->
                out.add("This cadre already has a change that takes effect on " + d + ". Choose that date or a later one."));
        int approved = ledger.approved(line);
        if (approved != r.getOldCount()) {
            out.add("The approved cadre has changed to " + approved + " since this request was written. Open the request and save it again.");
        }
        if (r.getNewCount() > r.getOldCount()) {
            if (designations.findById(r.getDesignationId()).filter(RefEntity::isActive).isEmpty()) out.add("The designation is not active.");
            if (grades.findById(r.getGradeId()).filter(RefEntity::isActive).isEmpty()) out.add("The grade is not active.");
            StructureRecords.Timeline timeline = structure.from(r.getEffectiveDate());
            for (LocalDate d : timeline.turningPoints()) {
                StructureState.UnitNode unit = timeline.on(d).getUnits().get(r.getUnitId());
                if (unit == null || !unit.isActive()) {
                    out.add("The unit is closed or does not exist on " + d.format(EffectiveDated.DISPLAY) + ".");
                    break;
                }
            }
        } else {
            long filled = ledger.filledFrom(line, r.getEffectiveDate());
            if (r.getNewCount() < filled && r.getExceptionReason() == null) {
                out.add(BELOW_FILLED + " (" + filled + " are filled). Reduce to " + filled
                        + " or more, or enter the reason for an authorized exception.");
            }
            long keep = Math.max(filled, r.getNewCount());
            long removable = removable(r).size();
            long active = ledger.activePosts(line).size();
            if (active - removable > keep) {
                out.add("Some vacant posts are covered by acting or temporary officers. End that cover before reducing the cadre to "
                        + r.getNewCount() + ".");
            } else if (r.getReductionAction() == PostStatus.ABOLISHED) {
                Set<Long> going = new HashSet<>();
                removable(r).stream().limit(Math.max(0, active - r.getNewCount())).forEach(p -> going.add(p.getPostId()));
                long reports = structure.on(r.getEffectiveDate()).getPosts().values().stream()
                        .filter(p -> p.getStatus() != PostStatus.ABOLISHED && !going.contains(p.getId()) && going.contains(p.getReportsToId())).count();
                if (reports > 0) {
                    out.add(reports + (reports == 1 ? " post reports" : " posts report") + " to a post that would be abolished. Change those reporting lines first, or freeze the surplus posts instead.");
                }
            }
        }
        return out;
    }

    /** Active posts that nobody holds or covers on or after the effective date, highest post number first. */
    private List<PostVersion> removable(CadreChangeRequest r) {
        List<PostVersion> active = new ArrayList<>(ledger.activePosts(r.line()));
        if (active.isEmpty()) return active;
        Set<Long> used = new HashSet<>();
        occupancies.findReaching(active.stream().map(PostVersion::getPostId).toList(), r.getEffectiveDate()).forEach(o -> used.add(o.getPostId()));
        active.removeIf(p -> used.contains(p.getPostId()));
        Collections.reverse(active);
        return active;
    }

    // ---- approval ------------------------------------------------------------------------------------------------

    @Transactional
    public RequestDto submit(Long id) {
        CadreChangeRequest r = editable(id);
        if (!attachments.existsByOwnerTypeAndOwnerId(Attachment.OwnerType.CADRE_REQUEST, id)) {
            throw new BusinessException("Attach the circular or Commission decision before submitting.");
        }
        requireValid(r);
        r.setStatus(RequestStatus.SUBMITTED);
        r.setSubmittedBy(CurrentUser.name());
        r.setSubmittedAt(Instant.now(clock));
        r.setDecidedBy(null);
        r.setDecidedAt(null);
        r.setDecisionRemarks(null);
        long filled = ledger.filledFrom(r.line(), r.getEffectiveDate());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("oldCount", r.getOldCount());
        facts.put("newCount", r.getNewCount());
        facts.put("change", r.getNewCount() - r.getOldCount());
        facts.put("exception", r.getNewCount() < filled);
        audit.record("SUBMIT", ENTITY, id, "Submitted " + summary(r), r.getReason(), null);
        workflow.start(new WorkflowService.Start(PROCESS, id, r.getRequestNo(), structureNames.load().line(r.getDesignationId(), r.getGradeId(), r.getUnitId())
                + ": " + r.getOldCount() + " to " + r.getNewCount(), r.getUnitId(), facts, r.getCreatedBy()));
        return get(id);
    }

    @Transactional
    public RequestDto approve(Long id, String remarks) {
        lock.acquire();
        CadreChangeRequest r = decidable(id);
        requireValid(r);
        // Earlier stages only record their approval; the change is made when the last stage approves.
        if (!workflow.approve(PROCESS, id, remarks)) return get(id);
        boolean exception = r.getNewCount() < ledger.filledFrom(r.line(), r.getEffectiveDate());
        if (exception && !scope.covers(Permission.CADRE_EXCEPTION_APPROVE, r.getUnitId())) {
            throw new BusinessException("This reduction goes below the filled posts. You do not have permission to approve such an exception.");
        }
        List<String> changes = adjustPosts(r);
        ledger.set(r.line(), r.getNewCount(), r.getEffectiveDate(), new CadreLedger.Source(r.getRequestNo(), r.getApprovingAuthority(),
                r.getReferenceNo(), exception ? r.getExceptionReason() : null));
        decide(r, RequestStatus.APPROVED, remarks);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("oldCount", r.getOldCount());
        details.put("newCount", r.getNewCount());
        details.put("effectiveDate", r.getEffectiveDate().toString());
        details.put("approvingAuthority", r.getApprovingAuthority());
        details.put("referenceNo", r.getReferenceNo());
        details.put("requestedBy", r.getSubmittedBy());
        details.put("posts", changes);
        audit.record(exception ? "APPROVE_EXCEPTION" : "APPROVE", ENTITY, id, "Approved " + summary(r),
                exception ? r.getExceptionReason() : trim(remarks), details);
        return get(id);
    }

    /** Makes the number of active posts match the approved number, except for holders kept by exception. */
    private List<String> adjustPosts(CadreChangeRequest r) {
        CadreLedger.Line line = r.line();
        LocalDate from = r.getEffectiveDate();
        List<String> log = new ArrayList<>();
        int active = ledger.activePosts(line).size();
        int missing = r.getNewCount() - active;
        if (missing > 0) {
            for (PostVersion frozen : ledger.posts(line).stream().filter(p -> p.getStatus() == PostStatus.FROZEN).limit(missing).toList()) {
                log.add(change(frozen, PostStatus.ACTIVE, r) + " reinstated");
                missing--;
            }
            String prefix = designations.findById(r.getDesignationId()).orElseThrow().getCode();
            int seq = posts.lastSequence(r.getDesignationId());
            for (int i = 0; i < missing; i++) {
                Post p = new Post();
                p.setDesignationId(r.getDesignationId());
                p.setGradeId(r.getGradeId());
                p.setSeqNo(++seq);
                p.setPostNo("%s-%03d".formatted(prefix, seq));
                posts.save(p);
                postVersions.save(PostVersion.of(p.getId(), r.getUnitId(), null, PostStatus.ACTIVE, from, r.getRequestNo(), CurrentUser.name()));
                log.add(p.getPostNo() + " created");
            }
        } else if (missing < 0) {
            List<PostVersion> removable = removable(r);
            for (PostVersion p : removable.subList(0, Math.min(-missing, removable.size()))) {
                log.add(change(p, r.getReductionAction(), r) + " " + r.getReductionAction().name().toLowerCase());
            }
        }
        return log;
    }

    private String change(PostVersion v, PostStatus status, CadreChangeRequest r) {
        String no = posts.findById(v.getPostId()).orElseThrow().getPostNo();
        v.supersedeFrom(r.getEffectiveDate(), "Post " + no);
        postVersions.save(PostVersion.of(v.getPostId(), v.getUnitId(), v.getReportsToId(), status, r.getEffectiveDate(), r.getRequestNo(),
                CurrentUser.name()));
        return no;
    }

    @Transactional
    public RequestDto refuse(Long id, RequestStatus outcome, String remarks) {
        CadreChangeRequest r = decidable(id);
        if (trim(remarks) == null) throw new BusinessException("Enter remarks that explain the decision.");
        workflow.refuse(PROCESS, id, outcome == RequestStatus.RETURNED ? WorkflowInstance.Status.RETURNED : WorkflowInstance.Status.REJECTED, remarks);
        decide(r, outcome, remarks);
        audit.record(outcome == RequestStatus.RETURNED ? "RETURN" : "REJECT", ENTITY, id,
                (outcome == RequestStatus.RETURNED ? "Returned " : "Rejected ") + summary(r), remarks.trim(), null);
        return get(id);
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    private CadreChangeRequest find(Long id) {
        return requests.findById(id).orElseThrow(() -> new NotFoundException("Cadre change request", id));
    }

    private CadreChangeRequest editable(Long id) {
        CadreChangeRequest r = find(id);
        scope.require(Permission.CADRE_EDIT, r.getUnitId(), r.getRequestNo());
        if (!r.getStatus().editable()) {
            throw new BusinessException(r.getRequestNo() + " can no longer be edited, because it is " + r.getStatus().name().toLowerCase() + ".");
        }
        return r;
    }

    private CadreChangeRequest decidable(Long id) {
        CadreChangeRequest r = find(id);
        if (r.getStatus() != RequestStatus.SUBMITTED) throw new BusinessException(r.getRequestNo() + " is not waiting for approval.");
        if (CurrentUser.name().equals(r.getSubmittedBy()) || CurrentUser.name().equals(r.getCreatedBy())) {
            throw new BusinessException("You prepared this request yourself, so someone else must decide on it.");
        }
        return r;
    }

    private void requireValid(CadreChangeRequest r) {
        List<String> issues = issues(r);
        if (!issues.isEmpty()) throw new BusinessException(issues);
    }

    private void decide(CadreChangeRequest r, RequestStatus outcome, String remarks) {
        r.setStatus(outcome);
        r.setDecidedBy(CurrentUser.name());
        r.setDecidedAt(Instant.now(clock));
        r.setDecisionRemarks(trim(remarks));
    }

    private String summary(CadreChangeRequest r) {
        return r.getRequestNo() + ": " + structureNames.load().line(r.getDesignationId(), r.getGradeId(), r.getUnitId()) + ", "
                + r.getOldCount() + " to " + r.getNewCount() + " from " + r.getEffectiveDate().format(EffectiveDated.DISPLAY);
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
