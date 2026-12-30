package lk.gov.ciaboc.hrms.organization;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.cadre.CadreLedger;
import lk.gov.ciaboc.hrms.common.*;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.establishment.PostVersion;
import lk.gov.ciaboc.hrms.establishment.PostVersionRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.workflow.WorkflowInstance;
import lk.gov.ciaboc.hrms.workflow.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Draft, submit, approve: the only way the official structure changes. */
@Service
@RequiredArgsConstructor
public class ChangeSetService {

    private static final String ENTITY = "Structure change";

    private final StructureChangeSetRepository sets;
    private final StructureChangeItemRepository items;
    private final OrgUnitRepository units;
    private final OrgUnitVersionRepository unitVersions;
    private final PositionCategoryVersionRepository categoryVersions;
    private final DesignationCategoryRepository designationCategories;
    private final PostVersionRepository postVersions;
    private final StructureRecords records;
    private final StructureValidator validator;
    private final StructureNames structureNames;
    private final CadreLedger ledger;
    private final AttachmentRepository attachments;
    private final AttachmentService attachmentService;
    private final AuditService audit;
    private final OfficialRecordLock lock;
    private final RequestNumbers numbers;
    private final Clock clock;
    private final WorkflowService workflow;

    /** The approval process of structure changes in the workflow engine. */
    public static final String PROCESS = "STRUCTURE_CHANGE";

    public record Details(String title, LocalDate effectiveDate, String reason, String referenceNo) {}

    public record ItemInput(ChangeType type, Long targetId, Long toId, UnitData unit) {}

    // ---- reading -------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChangeSetDto.Summary> list() {
        return sets.findAll(Sort.by(Sort.Direction.DESC, "id")).stream().map(s -> new ChangeSetDto.Summary(s.getId(), s.getChangeNo(),
                s.getTitle(), s.getEffectiveDate(), s.getStatus(), s.getCreatedBy(), s.getCreatedAt(), s.getSubmittedBy(), s.getSubmittedAt(),
                s.getDecidedBy(), s.getDecidedAt(), items.countByChangeSetId(s.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public ChangeSetDto get(Long id) {
        return dto(find(id));
    }

    private ChangeSetDto dto(StructureChangeSet s) {
        List<StructureChangeItem> list = items.findByChangeSetIdOrderById(s.getId());
        StructureNames.Lookup names = structureNames.load();
        boolean open = s.getStatus().editable() || s.getStatus() == RequestStatus.SUBMITTED;
        return new ChangeSetDto(s.getId(), s.getChangeNo(), s.getTitle(), s.getEffectiveDate(), s.getReason(), s.getReferenceNo(),
                s.getStatus(), s.getCreatedBy(), s.getCreatedAt(), s.getSubmittedBy(), s.getSubmittedAt(), s.getDecidedBy(),
                s.getDecidedAt(), s.getDecisionRemarks(),
                list.stream().map(i -> new ChangeSetDto.Item(i.getId(), i.getItemType(), i.getTargetId(), names.target(i), i.getFromId(),
                        names.side(i, i.getFromId()), i.getToId(), names.side(i, i.getToId()), i.getPayload())).toList(),
                open ? validator.validate(s.getEffectiveDate(), list) : List.of(),
                attachments.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.STRUCTURE_CHANGE, s.getId()));
    }

    // ---- editing a draft -----------------------------------------------------------------------------------------

    @Transactional
    public ChangeSetDto create(Details in) {
        StructureChangeSet s = new StructureChangeSet();
        s.setChangeNo(numbers.next("SCR"));
        s.setCreatedBy(CurrentUser.name());
        s.setTitle(blank(in.title()) ? "Structure change " + s.getChangeNo() : in.title().trim());
        s.setEffectiveDate(in.effectiveDate() == null ? LocalDate.now(clock) : in.effectiveDate());
        s.setReason(trim(in.reason()));
        s.setReferenceNo(trim(in.referenceNo()));
        sets.save(s);
        audit.record("CREATE", ENTITY, s.getId(), "Started draft " + s.getChangeNo());
        return dto(s);
    }

    @Transactional
    public ChangeSetDto update(Long id, Details in) {
        StructureChangeSet s = editable(id);
        if (blank(in.title()) || in.effectiveDate() == null) throw new BusinessException("Enter a title and an effective date.");
        s.setTitle(in.title().trim());
        s.setReason(trim(in.reason()));
        s.setReferenceNo(trim(in.referenceNo()));
        if (!s.getEffectiveDate().equals(in.effectiveDate())) {
            s.setEffectiveDate(in.effectiveDate());
            StructureState official = records.on(in.effectiveDate());
            items.findByChangeSetIdOrderById(id).forEach(i -> i.setFromId(officialValue(i.getItemType(), i.getTargetId(), official)));
        }
        audit.record("UPDATE", ENTITY, id, "Saved draft " + s.getChangeNo());
        return dto(s);
    }

    /** Adds one or more changes. If any of them breaks a rule, none is kept and the reasons are returned. */
    @Transactional
    public ChangeSetDto addItems(Long id, List<ItemInput> inputs) {
        StructureChangeSet s = editable(id);
        List<String> before = validator.validate(s.getEffectiveDate(), items.findByChangeSetIdOrderById(id));
        StructureState official = records.on(s.getEffectiveDate());
        for (ItemInput in : inputs) addItem(s, in, official);
        items.flush();
        List<String> added = new ArrayList<>(validator.validate(s.getEffectiveDate(), items.findByChangeSetIdOrderById(id)));
        added.removeAll(before);
        if (!added.isEmpty()) throw new BusinessException(added);
        return dto(s);
    }

    private void addItem(StructureChangeSet s, ItemInput in, StructureState official) {
        if (in.type() == ChangeType.CREATE_UNIT) {
            createUnit(s, in.unit());
            return;
        }
        if (in.targetId() == null) throw new BusinessException("Nothing was selected to change.");
        if (in.type() == ChangeType.UPDATE_UNIT) requireUnitData(in.unit());

        // A unit that so far exists only in this draft is edited in place.
        if (in.type().kind() == ChangeType.Kind.UNIT) {
            Optional<StructureChangeItem> creation = items.findByChangeSetIdAndItemTypeAndTargetId(s.getId(), ChangeType.CREATE_UNIT, in.targetId());
            if (creation.isPresent()) {
                StructureChangeItem c = creation.get();
                switch (in.type()) {
                    case UPDATE_UNIT -> c.setPayload(c.getPayload().withDetails(clean(in.unit())));
                    case MOVE_UNIT -> c.setPayload(c.getPayload().withParent(in.toId()));
                    default -> remove(s, c);
                }
                return;
            }
        }
        Long from = officialValue(in.type(), in.targetId(), official);
        Optional<StructureChangeItem> existing = items.findByChangeSetIdAndItemTypeAndTargetId(s.getId(), in.type(), in.targetId());
        boolean hasDestination = in.type() != ChangeType.UPDATE_UNIT && in.type() != ChangeType.CLOSE_UNIT;
        if (hasDestination && Objects.equals(from, in.toId())) {
            existing.ifPresent(items::delete); // moved back to where it officially is
            return;
        }
        StructureChangeItem i = existing.orElseGet(StructureChangeItem::new);
        i.setChangeSetId(s.getId());
        i.setItemType(in.type());
        i.setTargetId(in.targetId());
        i.setFromId(from);
        i.setToId(hasDestination ? in.toId() : null);
        i.setPayload(in.type() == ChangeType.UPDATE_UNIT ? clean(in.unit()) : null);
        items.save(i);
    }

    private void createUnit(StructureChangeSet s, UnitData d) {
        requireUnitData(d);
        if (blank(d.code()) || !d.code().trim().matches("[A-Za-z0-9_./-]{1,30}")) {
            throw new BusinessException("Enter a unit code of up to 30 letters, digits or _ . / - characters.");
        }
        if (d.parentId() == null) throw new BusinessException("Choose the unit that the new unit belongs to.");
        UnitData data = clean(d);
        if (units.existsByCodeIgnoreCase(data.code())) throw new BusinessException("The unit code " + data.code() + " is already in use.");
        OrgUnit u = new OrgUnit();
        u.setCode(data.code());
        u.setCreatedBy(CurrentUser.name());
        units.save(u);
        StructureChangeItem i = new StructureChangeItem();
        i.setChangeSetId(s.getId());
        i.setItemType(ChangeType.CREATE_UNIT);
        i.setTargetId(u.getId());
        i.setPayload(data);
        items.save(i);
    }

    @Transactional
    public ChangeSetDto removeItem(Long id, Long itemId) {
        StructureChangeSet s = editable(id);
        StructureChangeItem i = items.findById(itemId).filter(x -> x.getChangeSetId().equals(id))
                .orElseThrow(() -> new NotFoundException("Change item", itemId));
        remove(s, i);
        items.flush();
        return dto(s);
    }

    private void remove(StructureChangeSet s, StructureChangeItem i) {
        items.delete(i);
        if (i.getItemType() != ChangeType.CREATE_UNIT) return;
        Long unitId = i.getTargetId();
        boolean used = items.findByChangeSetIdOrderById(s.getId()).stream().anyMatch(o -> !o.getId().equals(i.getId()) && (
                (o.getItemType() == ChangeType.MOVE_UNIT || o.getItemType() == ChangeType.MOVE_POST) && unitId.equals(o.getToId())
                        || o.getItemType() == ChangeType.CREATE_UNIT && unitId.equals(o.getPayload().parentId())));
        if (used) {
            throw new BusinessException("Other changes in this draft place something in " + i.getPayload().nameEn() + ". Undo those first.");
        }
        items.flush();
        units.deleteById(unitId); // never official, so its code becomes free again
    }

    @Transactional
    public void discard(Long id) {
        StructureChangeSet s = editable(id);
        List<StructureChangeItem> all = items.findByChangeSetIdOrderById(id);
        all.stream().filter(i -> i.getItemType() == ChangeType.CREATE_UNIT).forEach(i -> units.deleteById(i.getTargetId()));
        s.setStatus(RequestStatus.DISCARDED);
        audit.record("DISCARD", ENTITY, id, "Discarded draft " + s.getChangeNo());
    }

    // ---- approval ------------------------------------------------------------------------------------------------

    @Transactional
    public ChangeSetDto submit(Long id) {
        StructureChangeSet s = editable(id);
        List<StructureChangeItem> list = items.findByChangeSetIdOrderById(id);
        if (list.isEmpty()) throw new BusinessException("The draft contains no changes yet.");
        if (blank(s.getReason())) throw new BusinessException("Enter the reason for the change before submitting.");
        requireValid(s, list);
        s.setStatus(RequestStatus.SUBMITTED);
        s.setSubmittedBy(CurrentUser.name());
        s.setSubmittedAt(Instant.now(clock));
        s.setDecidedBy(null);
        s.setDecidedAt(null);
        s.setDecisionRemarks(null);
        audit.record("SUBMIT", ENTITY, id, "Submitted " + s.getChangeNo() + " for approval", s.getReason(), null);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("changes", list.size());
        facts.put("unitsCreated", list.stream().filter(i -> i.getItemType() == ChangeType.CREATE_UNIT).count());
        facts.put("unitsClosed", list.stream().filter(i -> i.getItemType() == ChangeType.CLOSE_UNIT).count());
        workflow.start(new WorkflowService.Start(PROCESS, id, s.getChangeNo(), s.getTitle(), null, facts, s.getCreatedBy()));
        return dto(s);
    }

    @Transactional
    public ChangeSetDto approve(Long id, String remarks) {
        lock.acquire();
        StructureChangeSet s = decidable(id);
        List<StructureChangeItem> list = items.findByChangeSetIdOrderById(id);
        requireValid(s, list);
        // Earlier stages only record their approval; the structure changes when the last stage approves.
        if (!workflow.approve(PROCESS, id, remarks)) return dto(s);
        StructureNames.Lookup names = structureNames.load();
        apply(s, list);
        decide(s, RequestStatus.APPROVED, remarks);
        audit.record("APPROVE", ENTITY, id, "Approved " + s.getChangeNo() + " (" + s.getTitle() + "), effective "
                + s.getEffectiveDate().format(EffectiveDated.DISPLAY), trim(remarks), null);
        // One audit entry per change: who, when, from, to (requirement 7.5).
        for (StructureChangeItem i : list) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("changeNo", s.getChangeNo());
            details.put("requestedBy", s.getSubmittedBy());
            details.put("effectiveDate", s.getEffectiveDate().toString());
            details.put("from", names.side(i, i.getFromId()));
            details.put("to", names.side(i, i.getToId()));
            if (i.getPayload() != null) details.put("unit", i.getPayload());
            audit.record(i.getItemType().name(), i.getItemType().kind().name(), i.getTargetId(), describe(i, names), s.getReason(), details);
        }
        return dto(s);
    }

    @Transactional
    public ChangeSetDto refuse(Long id, RequestStatus outcome, String remarks) {
        StructureChangeSet s = decidable(id);
        if (blank(remarks)) throw new BusinessException("Enter remarks that explain the decision.");
        workflow.refuse(PROCESS, id, outcome == RequestStatus.RETURNED ? WorkflowInstance.Status.RETURNED : WorkflowInstance.Status.REJECTED, remarks);
        decide(s, outcome, remarks);
        if (outcome == RequestStatus.REJECTED) {
            items.findByChangeSetIdOrderById(id).stream().filter(i -> i.getItemType() == ChangeType.CREATE_UNIT)
                    .forEach(i -> units.deleteById(i.getTargetId()));
        }
        audit.record(outcome == RequestStatus.RETURNED ? "RETURN" : "REJECT", ENTITY, id,
                (outcome == RequestStatus.RETURNED ? "Returned " : "Rejected ") + s.getChangeNo(), remarks.trim(), null);
        return dto(s);
    }

    private void apply(StructureChangeSet s, List<StructureChangeItem> list) {
        LocalDate date = s.getEffectiveDate();
        StructureState target = records.on(date);
        Map<Long, Long> oldUnitOfPost = target.getPosts().values().stream()
                .collect(Collectors.toMap(StructureState.PostNode::getId, StructureState.PostNode::getUnitId));
        target.overlay(list);

        idsOf(list, ChangeType.Kind.UNIT).forEach(id -> {
            StructureState.UnitNode n = target.getUnits().get(id);
            unitVersions.findByUnitIdAndEffectiveToIsNull(id).ifPresent(v -> v.supersedeFrom(date, v.getNameEn()));
            OrgUnitVersion v = new OrgUnitVersion();
            UnitData d = n.getData();
            v.setUnitId(id);
            v.setNameEn(d.nameEn());
            v.setNameSi(d.nameSi());
            v.setNameTa(d.nameTa());
            v.setTypeId(d.typeId());
            v.setParentId(d.parentId());
            v.setLocationId(d.locationId());
            v.setCostCentreId(d.costCentreId());
            v.setStatus(n.isActive() ? UnitStatus.ACTIVE : UnitStatus.CLOSED);
            v.setChangeSetId(s.getId());
            unitVersions.save(stamp(v, date));
        });
        idsOf(list, ChangeType.Kind.CATEGORY).forEach(id -> {
            categoryVersions.findByCategoryIdAndEffectiveToIsNull(id).ifPresent(v -> v.supersedeFrom(date, "The category"));
            PositionCategoryVersion v = new PositionCategoryVersion();
            v.setCategoryId(id);
            v.setParentId(target.getCategoryParents().get(id));
            v.setChangeSetId(s.getId());
            categoryVersions.save(stamp(v, date));
        });
        idsOf(list, ChangeType.Kind.DESIGNATION).forEach(id -> {
            designationCategories.findByDesignationIdAndEffectiveToIsNull(id).ifPresent(v -> v.supersedeFrom(date, "The designation"));
            DesignationCategory v = new DesignationCategory();
            v.setDesignationId(id);
            v.setCategoryId(target.getDesignationCategories().get(id));
            v.setChangeSetId(s.getId());
            designationCategories.save(stamp(v, date));
        });

        // Posts that were frozen (no longer approved) in a unit that closes are abolished with it.
        Set<Long> posts = new TreeSet<>(idsOf(list, ChangeType.Kind.POST));
        target.getPosts().values().stream().filter(p -> p.getStatus() == PostStatus.FROZEN && !target.getUnits().get(p.getUnitId()).isActive())
                .forEach(p -> {
                    p.setStatus(PostStatus.ABOLISHED);
                    posts.add(p.getId());
                });
        for (Long id : posts) {
            StructureState.PostNode p = target.getPosts().get(id);
            postVersions.findByPostIdAndEffectiveToIsNull(id).ifPresent(v -> v.supersedeFrom(date, "Post " + p.getPostNo()));
            postVersions.save(PostVersion.of(id, p.getUnitId(), p.getReportsToId(), p.getStatus(), date, s.getChangeNo(), CurrentUser.name()));
        }

        // Moving a post moves its approved number with it, so the total approved cadre stays the same.
        Map<CadreLedger.Line, Integer> shift = new LinkedHashMap<>();
        list.stream().filter(i -> i.getItemType() == ChangeType.MOVE_POST).forEach(i -> {
            StructureState.PostNode p = target.getPosts().get(i.getTargetId());
            shift.merge(new CadreLedger.Line(p.getDesignationId(), p.getGradeId(), oldUnitOfPost.get(p.getId())), -1, Integer::sum);
            shift.merge(new CadreLedger.Line(p.getDesignationId(), p.getGradeId(), p.getUnitId()), 1, Integer::sum);
        });
        shift.forEach((line, delta) -> {
            if (delta != 0) {
                ledger.set(line, ledger.approved(line) + delta, date,
                        new CadreLedger.Source(s.getChangeNo(), "Structure change approved by " + CurrentUser.name(), s.getReferenceNo(), null));
            }
        });
    }

    private static Set<Long> idsOf(List<StructureChangeItem> list, ChangeType.Kind kind) {
        return list.stream().filter(i -> i.getItemType().kind() == kind).map(StructureChangeItem::getTargetId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static <T extends EffectiveDated> T stamp(T v, LocalDate from) {
        v.setEffectiveFrom(from);
        v.setCreatedBy(CurrentUser.name());
        return v;
    }

    static String describe(StructureChangeItem i, StructureNames.Lookup names) {
        String t = names.target(i);
        String from = names.side(i, i.getFromId());
        String to = names.side(i, i.getToId());
        return switch (i.getItemType()) {
            case CREATE_UNIT -> "Created unit " + t;
            case UPDATE_UNIT -> "Changed details of " + t;
            case MOVE_UNIT -> "Moved unit " + t + " from " + from + " to " + to;
            case CLOSE_UNIT -> "Closed unit " + t;
            case MOVE_POST -> "Moved post " + t + " from " + from + " to " + to;
            case SET_REPORTING -> "Changed reporting line of " + t + " from " + from + " to " + to;
            case CATEGORIZE_DESIGNATION -> "Moved designation " + t + " from " + from + " to " + to;
            case MOVE_CATEGORY -> "Moved category " + t + " from " + from + " to " + to;
        };
    }

    // ---- helpers -------------------------------------------------------------------------------------------------

    public StructureChangeSet find(Long id) {
        return sets.findById(id).orElseThrow(() -> new NotFoundException("Structure change", id));
    }

    public StructureChangeSet editable(Long id) {
        StructureChangeSet s = find(id);
        if (!s.getStatus().editable()) throw new BusinessException(s.getChangeNo() + " can no longer be edited, because it is " + s.getStatus().name().toLowerCase() + ".");
        return s;
    }

    private StructureChangeSet decidable(Long id) {
        StructureChangeSet s = find(id);
        if (s.getStatus() != RequestStatus.SUBMITTED) throw new BusinessException(s.getChangeNo() + " is not waiting for approval.");
        if (CurrentUser.name().equals(s.getSubmittedBy()) || CurrentUser.name().equals(s.getCreatedBy())) {
            throw new BusinessException("You prepared this change yourself, so someone else must decide on it.");
        }
        return s;
    }

    private void decide(StructureChangeSet s, RequestStatus outcome, String remarks) {
        s.setStatus(outcome);
        s.setDecidedBy(CurrentUser.name());
        s.setDecidedAt(Instant.now(clock));
        s.setDecisionRemarks(trim(remarks));
    }

    private void requireValid(StructureChangeSet s, List<StructureChangeItem> list) {
        List<String> issues = validator.validate(s.getEffectiveDate(), list);
        if (!issues.isEmpty()) throw new BusinessException(issues);
    }

    private static Long officialValue(ChangeType type, Long targetId, StructureState official) {
        return switch (type) {
            case MOVE_UNIT -> official.unitParent(targetId);
            case MOVE_POST -> official.getPosts().containsKey(targetId) ? official.getPosts().get(targetId).getUnitId() : null;
            case SET_REPORTING -> official.supervisor(targetId);
            case CATEGORIZE_DESIGNATION -> official.getDesignationCategories().get(targetId);
            case MOVE_CATEGORY -> official.getCategoryParents().get(targetId);
            case CREATE_UNIT, UPDATE_UNIT, CLOSE_UNIT -> null;
        };
    }

    private static void requireUnitData(UnitData d) {
        if (d == null || blank(d.nameEn()) || d.typeId() == null) throw new BusinessException("Enter the unit's name and type.");
        for (String n : Arrays.asList(d.nameEn(), d.nameSi(), d.nameTa())) {
            if (n != null && n.length() > 200) throw new BusinessException("A unit name can have at most 200 characters.");
        }
    }

    private static UnitData clean(UnitData d) {
        return new UnitData(d.code() == null ? null : d.code().trim().toUpperCase(), d.nameEn().trim(), trim(d.nameSi()), trim(d.nameTa()),
                d.typeId(), d.parentId(), d.locationId(), d.costCentreId());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return blank(s) ? null : s.trim();
    }

    // ---- documents -----------------------------------------------------------------------------------------------

    @Transactional
    public void attach(Long id, String fileName, byte[] content) {
        StructureChangeSet s = editable(id);
        attachmentService.store(Attachment.OwnerType.STRUCTURE_CHANGE, id, s.getChangeNo(), fileName, content);
    }

    @Transactional
    public void detach(Long id, Long attachmentId) {
        editable(id);
        attachmentService.delete(attachmentService.find(Attachment.OwnerType.STRUCTURE_CHANGE, id, attachmentId));
    }
}
