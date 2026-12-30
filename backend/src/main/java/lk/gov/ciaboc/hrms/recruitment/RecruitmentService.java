package lk.gov.ciaboc.hrms.recruitment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.common.RequestNumbers;
import lk.gov.ciaboc.hrms.common.StaffingChanged;
import lk.gov.ciaboc.hrms.establishment.Basis;
import lk.gov.ciaboc.hrms.establishment.PostOccupancy;
import lk.gov.ciaboc.hrms.establishment.PostOccupancyRepository;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.masterdata.Grade;
import lk.gov.ciaboc.hrms.masterdata.GradeRepository;
import lk.gov.ciaboc.hrms.organization.StructureRecords;
import lk.gov.ciaboc.hrms.organization.StructureState;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.workflow.WorkflowInstance;
import lk.gov.ciaboc.hrms.workflow.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Job adverts and the applications sent in for them (SRS 3.6, 3.7). An advert names vacant posts, is approved through
 * the workflow engine, and is then published on the public careers page until its closing date.
 */
@Service
@RequiredArgsConstructor
public class RecruitmentService {

    public static final String PROCESS = "VACANCY_ADVERT";
    private static final String ENTITY = "VacancyAdvert";
    private static final String APPLICATION = "JobApplication";
    /** Adverts that hold their posts. Drafts do not, so a forgotten draft never blocks a real advert; they are checked on submission. */
    private static final Set<VacancyAdvert.Status> HOLDING = EnumSet.of(VacancyAdvert.Status.SUBMITTED, VacancyAdvert.Status.APPROVED,
            VacancyAdvert.Status.PUBLISHED);

    private final VacancyAdvertRepository adverts;
    private final JobApplicationRepository applications;
    private final AttachmentRepository attachmentRecords;
    private final AttachmentService attachments;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final StructureRecords structure;
    private final PostOccupancyRepository occupancies;
    private final WorkflowService workflow;
    private final RequestNumbers numbers;
    private final AuditService audit;
    private final Clock clock;
    private final SchemeOfRecruitmentRepository schemes;
    private final lk.gov.ciaboc.hrms.vacancy.VacancyRepository vacancies;
    private final ApplicationEventPublisher events;

    // ---- views -----------------------------------------------------------------------------------------------------------

    public record PostRef(Long id, String postNo, Long unitId, String unit, String coverage) {}

    public record Summary(Long id, String advertNo, String title, Long designationId, String designation, int posts, LocalDate closingDate,
            VacancyAdvert.Status status, boolean acceptingApplications, long applications, long newApplications, String createdBy,
            Instant createdAt) {}

    public record AdvertDto(Long id, String advertNo, String title, Long designationId, String designation, Long gradeId, String grade,
            List<PostRef> posts, String description, String requirements, String selectionMethod, String salaryScale, LocalDate closingDate,
            VacancyAdvert.Status status, boolean acceptingApplications, long applications, String createdBy, Instant createdAt,
            String submittedBy, Instant submittedAt, String decidedBy, Instant decidedAt, String decisionRemarks, String publishedBy,
            Instant publishedAt, String closedBy, Instant closedAt, String closeReason, int version, List<String> issues, Long sorId, String sorNo,
            String sorTitle, List<VacancyRef> vacancies) {}

    /** The vacancies an advert answers; applications to the advert are applications for these (requirement 5.6). */
    public record VacancyRef(Long id, String vacancyNo, Long postId, String status) {}

    public record Input(String title, Long designationId, Long gradeId, List<Long> postIds, String description, String requirements,
            String selectionMethod, String salaryScale, LocalDate closingDate, Long sorId) {}

    @Transactional(readOnly = true)
    public List<Summary> list() {
        LocalDate today = LocalDate.now(clock);
        Map<Long, JobApplicationRepository.Count> counts = applications.counts(JobApplication.Status.RECEIVED).stream()
                .collect(Collectors.toMap(JobApplicationRepository.Count::getAdvertId, Function.identity()));
        Map<Long, String> names = designationNames();
        return adverts.findAllByOrderByIdDesc().stream().map(a -> {
            JobApplicationRepository.Count c = counts.get(a.getId());
            return new Summary(a.getId(), a.getAdvertNo(), a.getTitle(), a.getDesignationId(), names.get(a.getDesignationId()), a.getPostIds().size(),
                    a.getClosingDate(), a.getStatus(), a.acceptsApplications(today), c == null ? 0 : c.getTotal(), c == null ? 0 : c.getFresh(),
                    a.getCreatedBy(), a.getCreatedAt());
        }).toList();
    }

    /** Recruitment staff see every advert; an approver sees the adverts the workflow lets them follow. */
    @Transactional(readOnly = true)
    public AdvertDto get(Long id) {
        VacancyAdvert a = find(id);
        if (!CurrentUser.has(Permission.RECRUITMENT_MANAGE) && !CurrentUser.has(Permission.RECRUITMENT_APPROVE)
                && !CurrentUser.has(Permission.AUDIT_VIEW)) {
            if (a.getStatus() == VacancyAdvert.Status.DRAFT) throw new OutOfScopeException("You cannot see this advert.");
            workflow.status(PROCESS, id); // refuses anyone who takes no part in its approval
        }
        return dto(a);
    }

    private AdvertDto dto(VacancyAdvert a) {
        LocalDate today = LocalDate.now(clock);
        StructureState s = structure.on(today);
        Map<Long, List<PostOccupancy>> held = occupancies.findInForce(today).stream().collect(Collectors.groupingBy(PostOccupancy::getPostId));
        List<PostRef> posts = a.getPostIds().stream().map(pid -> {
            StructureState.PostNode p = s.getPosts().get(pid);
            if (p == null) return new PostRef(pid, "#" + pid, null, null, "ABOLISHED");
            StructureState.UnitNode u = s.getUnits().get(p.getUnitId());
            return new PostRef(pid, p.getPostNo(), p.getUnitId(), u == null ? null : u.getData().nameEn(),
                    lk.gov.ciaboc.hrms.establishment.Coverage.of(p.getStatus(), held.getOrDefault(pid, List.of())).name());
        }).toList();
        long count = applications.findByAdvertIdOrderById(a.getId()).size();
        SchemeOfRecruitment sor = a.getSorId() == null ? null : schemes.findById(a.getSorId()).orElse(null);
        return new AdvertDto(a.getId(), a.getAdvertNo(), a.getTitle(), a.getDesignationId(), designationNames().get(a.getDesignationId()),
                a.getGradeId(), a.getGradeId() == null ? null : grades.findById(a.getGradeId()).map(Grade::getNameEn).orElse(null), posts,
                a.getDescription(), a.getRequirements(), a.getSelectionMethod(), a.getSalaryScale(), a.getClosingDate(), a.getStatus(),
                a.acceptsApplications(today), count, a.getCreatedBy(), a.getCreatedAt(), a.getSubmittedBy(), a.getSubmittedAt(), a.getDecidedBy(),
                a.getDecidedAt(), a.getDecisionRemarks(), a.getPublishedBy(), a.getPublishedAt(), a.getClosedBy(), a.getClosedAt(),
                a.getCloseReason(), a.getVersion(), checked(a) ? problems(a) : List.of(), a.getSorId(),
                sor == null ? null : sor.getSorNo(), sor == null ? null : sor.getTitle(),
                vacancies.findByAdvertIdOrderById(a.getId() == null ? -1L : a.getId()).stream()
                        .map(v -> new VacancyRef(v.getId(), v.getVacancyNo(), v.getPostId(), v.getStatus().name())).toList());
    }

    /** Problems are worth showing while the advert can still go ahead. */
    private static boolean checked(VacancyAdvert a) {
        return a.getStatus().editable() || a.getStatus() == VacancyAdvert.Status.SUBMITTED || a.getStatus() == VacancyAdvert.Status.APPROVED;
    }

    // ---- preparing -------------------------------------------------------------------------------------------------------

    @Transactional
    public AdvertDto create(Input in) {
        VacancyAdvert a = new VacancyAdvert();
        a.setAdvertNo(numbers.next("VAC"));
        a.setCreatedBy(CurrentUser.name());
        a.setCreatedAt(Instant.now(clock));
        apply(a, in);
        adverts.save(a);
        audit.record("CREATE", ENTITY, a.getId(), "Prepared job advert " + a.getAdvertNo() + ": " + a.getTitle());
        return dto(a);
    }

    @Transactional
    public AdvertDto update(Long id, Input in) {
        VacancyAdvert a = editable(id);
        apply(a, in);
        audit.record("UPDATE", ENTITY, id, "Changed job advert " + a.getAdvertNo());
        return dto(a);
    }

    /** A draft or returned advert that will not go ahead. It is kept, marked withdrawn. */
    @Transactional
    public AdvertDto discard(Long id, String reason) {
        VacancyAdvert a = editable(id);
        close(a, VacancyAdvert.Status.WITHDRAWN, reason == null || reason.isBlank() ? "Discarded before approval" : reason.trim());
        audit.record("WITHDRAW", ENTITY, id, "Discarded job advert " + a.getAdvertNo(), a.getCloseReason(), null);
        return dto(a);
    }

    private void apply(VacancyAdvert a, Input in) {
        a.setTitle(required(in.title(), "Enter the title of the advert.", 200));
        if (in.designationId() == null) throw new BusinessException("Choose the designation being recruited.");
        designations.findById(in.designationId()).orElseThrow(() -> new BusinessException("The designation does not exist."));
        if (in.gradeId() != null) grades.findById(in.gradeId()).orElseThrow(() -> new BusinessException("The grade does not exist."));
        a.setDesignationId(in.designationId());
        a.setGradeId(in.gradeId());
        a.setDescription(required(in.description(), "Describe the post and its duties.", 20_000));
        a.setRequirements(required(in.requirements(), "Enter the qualifications and experience required.", 20_000));
        a.setSelectionMethod(optional(in.selectionMethod(), 5_000));
        a.setSalaryScale(optional(in.salaryScale(), 200));
        if (in.closingDate() == null) throw new BusinessException("Enter the closing date for applications.");
        a.setClosingDate(in.closingDate());
        a.setPostIds(new LinkedHashSet<>(in.postIds() == null ? List.of() : in.postIds()));
        if (in.sorId() != null) schemes.findById(in.sorId()).orElseThrow(() -> new BusinessException("The scheme of recruitment does not exist."));
        a.setSorId(in.sorId());
    }

    /** Problems that stop an advert being submitted or published. */
    private List<String> problems(VacancyAdvert a) {
        List<String> out = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);
        if (!a.getClosingDate().isAfter(today)) out.add("The closing date must be after today.");
        if (a.getPostIds().isEmpty()) out.add("Choose at least one vacant post for this advert.");
        // Requirement 5.5: an advert follows an approved scheme of recruitment for the designation.
        SchemeOfRecruitment sor = a.getSorId() == null ? null : schemes.findById(a.getSorId()).orElse(null);
        if (sor == null) {
            out.add("Link the approved scheme of recruitment for this designation.");
        } else {
            if (sor.getStatus() != SchemeOfRecruitment.Status.APPROVED) {
                out.add("Scheme " + sor.getSorNo() + " is " + sor.getStatus().name().toLowerCase() + ", not approved and in force.");
            }
            if (!sor.getDesignationId().equals(a.getDesignationId())) out.add("Scheme " + sor.getSorNo() + " is for another designation.");
            else if (sor.getGradeId() != null && a.getGradeId() != null && !sor.getGradeId().equals(a.getGradeId())) {
                out.add("Scheme " + sor.getSorNo() + " is for another grade.");
            }
        }
        StructureState s = structure.on(today);
        Map<Long, List<PostOccupancy>> held = occupancies.findInForce(today).stream()
                .filter(o -> a.getPostIds().contains(o.getPostId())).collect(Collectors.groupingBy(PostOccupancy::getPostId));
        for (Long pid : a.getPostIds()) {
            StructureState.PostNode p = s.getPosts().get(pid);
            if (p == null || p.getStatus() == PostStatus.ABOLISHED) {
                out.add("Post #" + pid + " no longer exists.");
                continue;
            }
            if (!p.getDesignationId().equals(a.getDesignationId())) out.add(p.getPostNo() + " is not a post of the advertised designation.");
            if (p.getStatus() == PostStatus.FROZEN) out.add(p.getPostNo() + " is frozen and cannot be filled.");
            boolean permanentlyFilled = held.getOrDefault(pid, List.of()).stream()
                    .anyMatch(o -> o.getBasis() == Basis.PERMANENT && o.getEffectiveTo() == null);
            if (permanentlyFilled) out.add(p.getPostNo() + " has a permanent holder with no leaving date, so it is not vacant.");
        }
        if (!a.getPostIds().isEmpty()) {
            for (VacancyAdvert other : adverts.findHolding(a.getPostIds(), HOLDING, a.getId() == null ? -1L : a.getId())) {
                Set<Long> shared = new LinkedHashSet<>(other.getPostIds());
                shared.retainAll(a.getPostIds());
                out.add("Advert " + other.getAdvertNo() + " (" + other.getStatus().name().toLowerCase() + ") already covers "
                        + shared.stream().map(pid -> s.getPosts().containsKey(pid) ? s.getPosts().get(pid).getPostNo() : "#" + pid)
                                .collect(Collectors.joining(", ")) + ".");
            }
        }
        return out;
    }

    private void requireValid(VacancyAdvert a) {
        List<String> p = problems(a);
        if (!p.isEmpty()) throw new BusinessException(String.join(" ", p));
    }

    // ---- approval --------------------------------------------------------------------------------------------------------

    @Transactional
    public AdvertDto submit(Long id) {
        VacancyAdvert a = editable(id);
        requireValid(a);
        a.setStatus(VacancyAdvert.Status.SUBMITTED);
        a.setSubmittedBy(CurrentUser.name());
        a.setSubmittedAt(Instant.now(clock));
        a.setDecidedBy(null);
        a.setDecidedAt(null);
        a.setDecisionRemarks(null);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("posts", a.getPostIds().size());
        events.publishEvent(new StaffingChanged("adverts"));
        audit.record("SUBMIT", ENTITY, id, "Submitted job advert " + a.getAdvertNo() + " for approval");
        workflow.start(new WorkflowService.Start(PROCESS, id, a.getAdvertNo(), a.getTitle(), null, facts, a.getCreatedBy()));
        return dto(a);
    }

    @Transactional
    public AdvertDto approve(Long id, String remarks) {
        VacancyAdvert a = decidable(id);
        requireValid(a);
        if (!workflow.approve(PROCESS, id, remarks)) return dto(a);
        decide(a, VacancyAdvert.Status.APPROVED, remarks);
        events.publishEvent(new StaffingChanged("adverts"));
        audit.record("APPROVE", ENTITY, id, "Approved job advert " + a.getAdvertNo(), trim(remarks), null);
        return dto(a);
    }

    @Transactional
    public AdvertDto refuse(Long id, VacancyAdvert.Status outcome, String remarks) {
        VacancyAdvert a = decidable(id);
        if (trim(remarks) == null) throw new BusinessException("Enter remarks that explain the decision.");
        workflow.refuse(PROCESS, id, outcome == VacancyAdvert.Status.RETURNED ? WorkflowInstance.Status.RETURNED : WorkflowInstance.Status.REJECTED,
                remarks);
        decide(a, outcome, remarks);
        events.publishEvent(new StaffingChanged("adverts"));
        audit.record(outcome == VacancyAdvert.Status.RETURNED ? "RETURN" : "REJECT", ENTITY, id,
                (outcome == VacancyAdvert.Status.RETURNED ? "Returned job advert " : "Rejected job advert ") + a.getAdvertNo(), remarks.trim(), null);
        return dto(a);
    }

    // ---- publishing ------------------------------------------------------------------------------------------------------

    /** Puts an approved advert on the public careers page. */
    @Transactional
    public AdvertDto publish(Long id) {
        VacancyAdvert a = find(id);
        if (a.getStatus() != VacancyAdvert.Status.APPROVED) {
            throw new BusinessException("Only an approved advert can be published. " + a.getAdvertNo() + " is " + a.getStatus().name().toLowerCase() + ".");
        }
        requireValid(a);
        a.setStatus(VacancyAdvert.Status.PUBLISHED);
        a.setPublishedBy(CurrentUser.name());
        a.setPublishedAt(Instant.now(clock));
        events.publishEvent(new StaffingChanged("adverts"));
        audit.record("PUBLISH", ENTITY, id, "Published job advert " + a.getAdvertNo() + " on the careers page, closing " + a.getClosingDate());
        return dto(a);
    }

    /** Stops accepting applications (published), or cancels an approved advert that was never published. */
    @Transactional
    public AdvertDto close(Long id, String reason) {
        VacancyAdvert a = find(id);
        if (trim(reason) == null) throw new BusinessException("Enter the reason for closing the advert.");
        if (a.getStatus() == VacancyAdvert.Status.PUBLISHED) close(a, VacancyAdvert.Status.CLOSED, reason.trim());
        else if (a.getStatus() == VacancyAdvert.Status.APPROVED) close(a, VacancyAdvert.Status.WITHDRAWN, reason.trim());
        else throw new BusinessException(a.getAdvertNo() + " is " + a.getStatus().name().toLowerCase() + ", so it cannot be closed.");
        audit.record(a.getStatus() == VacancyAdvert.Status.CLOSED ? "CLOSE" : "WITHDRAW", ENTITY, id,
                (a.getStatus() == VacancyAdvert.Status.CLOSED ? "Closed job advert " : "Withdrew job advert ") + a.getAdvertNo(), a.getCloseReason(), null);
        return dto(a);
    }

    private void close(VacancyAdvert a, VacancyAdvert.Status status, String reason) {
        events.publishEvent(new StaffingChanged("adverts"));
        a.setStatus(status);
        a.setClosedBy(CurrentUser.name());
        a.setClosedAt(Instant.now(clock));
        a.setCloseReason(reason);
    }

    // ---- applications ----------------------------------------------------------------------------------------------------

    public record CvInfo(Long id, String fileName, long sizeBytes) {}

    public record ApplicationDto(Long id, String applicationNo, Long advertId, String fullName, String nic, LocalDate dateOfBirth, String gender,
            String email, String phone, String address, String qualifications, String experience, Instant submittedAt,
            JobApplication.Status status, String statusNote, String statusBy, Instant statusAt, List<CvInfo> cv, int version) {}

    @Transactional // not read-only: viewing applicants' details is written to the audit trail
    public List<ApplicationDto> applications(Long advertId) {
        VacancyAdvert a = find(advertId);
        audit.record("VIEW", ENTITY, advertId, "Viewed the applications for " + a.getAdvertNo());
        return applications.findByAdvertIdOrderById(advertId).stream().map(this::dto).toList();
    }

    private ApplicationDto dto(JobApplication j) {
        List<CvInfo> cv = attachmentRecords.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.JOB_APPLICATION, j.getId()).stream()
                .map(i -> new CvInfo(i.id(), i.fileName(), i.sizeBytes())).toList();
        return new ApplicationDto(j.getId(), j.getApplicationNo(), j.getAdvertId(), j.getFullName(), j.getNic(), j.getDateOfBirth(), j.getGender(),
                j.getEmail(), j.getPhone(), j.getAddress(), j.getQualifications(), j.getExperience(), j.getSubmittedAt(), j.getStatus(),
                j.getStatusNote(), j.getStatusBy(), j.getStatusAt(), cv, j.getVersion());
    }

    /** Opening a CV is recorded in the audit trail. */
    @Transactional
    public ResponseEntity<byte[]> cv(Long advertId, Long applicationId, Long fileId) {
        JobApplication j = application(advertId, applicationId);
        return attachments.download(attachments.find(Attachment.OwnerType.JOB_APPLICATION, j.getId(), fileId));
    }

    @Transactional
    public ApplicationDto setStatus(Long advertId, Long applicationId, JobApplication.Status status, String note, Integer version) {
        JobApplication j = application(advertId, applicationId);
        if (status == null) throw new BusinessException("Choose the new status.");
        if (version != null && version != j.getVersion()) {
            throw new BusinessException("Someone else changed " + j.getApplicationNo() + " a moment ago. Reload and try again.");
        }
        if ((status == JobApplication.Status.SELECTED || status == JobApplication.Status.NOT_SELECTED)
                && j.getStatus() != JobApplication.Status.SHORTLISTED && j.getStatus() != JobApplication.Status.SELECTED
                && j.getStatus() != JobApplication.Status.NOT_SELECTED) {
            throw new BusinessException("Shortlist the applicant before recording a selection decision.");
        }
        if ((status == JobApplication.Status.NOT_SHORTLISTED || status == JobApplication.Status.NOT_SELECTED) && trim(note) == null) {
            throw new BusinessException("Enter the reason, for example the requirement the applicant does not meet.");
        }
        JobApplication.Status before = j.getStatus();
        j.setStatus(status);
        j.setStatusNote(optional(note, 2_000));
        j.setStatusBy(CurrentUser.name());
        j.setStatusAt(Instant.now(clock));
        applications.saveAndFlush(j); // so the version returned is the one the next change must quote
        audit.record("STATUS", APPLICATION, j.getId(), j.getApplicationNo() + ": " + before + " to " + status, trim(note), null);
        return dto(j);
    }

    private JobApplication application(Long advertId, Long applicationId) {
        return applications.findById(applicationId).filter(j -> j.getAdvertId().equals(advertId))
                .orElseThrow(() -> new NotFoundException("Application", applicationId));
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    VacancyAdvert find(Long id) {
        return adverts.findById(id).orElseThrow(() -> new NotFoundException("Job advert", id));
    }

    private VacancyAdvert editable(Long id) {
        VacancyAdvert a = find(id);
        if (!a.getStatus().editable()) {
            throw new BusinessException(a.getAdvertNo() + " can no longer be edited, because it is " + a.getStatus().name().toLowerCase() + ".");
        }
        return a;
    }

    private VacancyAdvert decidable(Long id) {
        VacancyAdvert a = find(id);
        if (a.getStatus() != VacancyAdvert.Status.SUBMITTED) {
            throw new BusinessException(a.getAdvertNo() + " is not waiting for approval.");
        }
        return a;
    }

    private void decide(VacancyAdvert a, VacancyAdvert.Status status, String remarks) {
        a.setStatus(status);
        a.setDecidedBy(CurrentUser.name());
        a.setDecidedAt(Instant.now(clock));
        a.setDecisionRemarks(trim(remarks));
    }

    Map<Long, String> designationNames() {
        return designations.findAll().stream().collect(Collectors.toMap(Designation::getId, Designation::getNameEn));
    }

    static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String required(String s, String message, int max) {
        String t = trim(s);
        if (t == null) throw new BusinessException(message);
        if (t.length() > max) throw new BusinessException("Shorten the text to at most " + max + " characters.");
        return t;
    }

    static String optional(String s, int max) {
        String t = trim(s);
        if (t != null && t.length() > max) throw new BusinessException("Shorten the text to at most " + max + " characters.");
        return t;
    }
}
