package lk.gov.ciaboc.hrms.recruitment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.common.RequestNumbers;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.masterdata.Grade;
import lk.gov.ciaboc.hrms.masterdata.GradeRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.workflow.WorkflowInstance;
import lk.gov.ciaboc.hrms.workflow.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The register of schemes of recruitment (requirement 5.5). A scheme is recorded with its official reference and the
 * approved document, approved through the workflow engine, and then linked to the adverts that follow it. Approving a
 * new scheme for a designation supersedes the one in force.
 */
@Service
@RequiredArgsConstructor
public class SchemeService {

    public static final String PROCESS = "SCHEME_OF_RECRUITMENT";
    private static final String ENTITY = "SchemeOfRecruitment";

    private final SchemeOfRecruitmentRepository schemes;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final AttachmentService attachments;
    private final AttachmentRepository attachmentRecords;
    private final WorkflowService workflow;
    private final RequestNumbers numbers;
    private final AuditService audit;
    private final Clock clock;

    public record Document(Long id, String fileName, long sizeBytes, String uploadedBy, Instant uploadedAt) {}

    public record SchemeDto(Long id, String sorNo, String title, Long designationId, String designation, Long gradeId, String grade,
            String referenceNo, String approvingBody, LocalDate effectiveFrom, String summary, SchemeOfRecruitment.Status status,
            String createdBy, Instant createdAt, String submittedBy, Instant submittedAt, String decidedBy, Instant decidedAt,
            String decisionRemarks, String supersededByNo, Instant supersededAt, List<Document> documents, int version, List<String> issues) {}

    public record Input(String title, Long designationId, Long gradeId, String referenceNo, String approvingBody, LocalDate effectiveFrom,
            String summary) {}

    @Transactional(readOnly = true)
    public List<SchemeDto> list() {
        return schemes.findAllByOrderByIdDesc().stream().map(this::dto).toList();
    }

    /** Recruitment staff see every scheme; an approver sees the schemes the workflow lets them follow. */
    @Transactional(readOnly = true)
    public SchemeDto get(Long id) {
        return dto(visible(id));
    }

    private SchemeOfRecruitment visible(Long id) {
        SchemeOfRecruitment s = find(id);
        if (!CurrentUser.has(Permission.RECRUITMENT_MANAGE) && !CurrentUser.has(Permission.RECRUITMENT_APPROVE)
                && !CurrentUser.has(Permission.AUDIT_VIEW)) {
            if (s.getStatus() == SchemeOfRecruitment.Status.DRAFT) throw new OutOfScopeException("You cannot see this scheme.");
            workflow.status(PROCESS, id); // refuses anyone who takes no part in its approval
        }
        return s;
    }

    /** The scheme in force for a designation and grade: one for that grade, else one for the designation as a whole. */
    @Transactional(readOnly = true)
    public SchemeOfRecruitment inForce(Long designationId, Long gradeId) {
        List<SchemeOfRecruitment> list = schemes.findByDesignationIdAndStatus(designationId, SchemeOfRecruitment.Status.APPROVED);
        return list.stream().filter(s -> gradeId != null && gradeId.equals(s.getGradeId())).findFirst()
                .orElse(list.stream().filter(s -> s.getGradeId() == null).findFirst().orElse(null));
    }

    SchemeDto dto(SchemeOfRecruitment s) {
        List<Document> docs = attachmentRecords.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.SCHEME_OF_RECRUITMENT, s.getId()).stream()
                .map(i -> new Document(i.id(), i.fileName(), i.sizeBytes(), i.uploadedBy(), i.uploadedAt())).toList();
        String supersededBy = s.getSupersededBy() == null ? null : schemes.findById(s.getSupersededBy()).map(SchemeOfRecruitment::getSorNo).orElse(null);
        boolean checked = s.getStatus().editable() || s.getStatus() == SchemeOfRecruitment.Status.SUBMITTED;
        return new SchemeDto(s.getId(), s.getSorNo(), s.getTitle(), s.getDesignationId(),
                designations.findById(s.getDesignationId()).map(Designation::getNameEn).orElse(null), s.getGradeId(),
                s.getGradeId() == null ? null : grades.findById(s.getGradeId()).map(Grade::getNameEn).orElse(null), s.getReferenceNo(),
                s.getApprovingBody(), s.getEffectiveFrom(), s.getSummary(), s.getStatus(), s.getCreatedBy(), s.getCreatedAt(), s.getSubmittedBy(),
                s.getSubmittedAt(), s.getDecidedBy(), s.getDecidedAt(), s.getDecisionRemarks(), supersededBy, s.getSupersededAt(), docs,
                s.getVersion(), checked ? problems(s, docs.size()) : List.of());
    }

    // ---- preparing -------------------------------------------------------------------------------------------------------

    @Transactional
    public SchemeDto create(Input in) {
        SchemeOfRecruitment s = new SchemeOfRecruitment();
        s.setSorNo(numbers.next("SOR"));
        s.setCreatedBy(CurrentUser.name());
        s.setCreatedAt(Instant.now(clock));
        apply(s, in);
        schemes.save(s);
        audit.record("CREATE", ENTITY, s.getId(), "Recorded scheme of recruitment " + s.getSorNo() + ": " + s.getTitle());
        return dto(s);
    }

    @Transactional
    public SchemeDto update(Long id, Input in) {
        SchemeOfRecruitment s = editable(id);
        apply(s, in);
        audit.record("UPDATE", ENTITY, id, "Changed scheme of recruitment " + s.getSorNo());
        return dto(s);
    }

    @Transactional
    public SchemeDto discard(Long id, String reason) {
        SchemeOfRecruitment s = editable(id);
        s.setStatus(SchemeOfRecruitment.Status.WITHDRAWN);
        s.setDecisionRemarks(RecruitmentService.trim(reason) == null ? "Discarded before approval" : reason.trim());
        audit.record("WITHDRAW", ENTITY, id, "Discarded scheme of recruitment " + s.getSorNo(), s.getDecisionRemarks(), null);
        return dto(s);
    }

    private void apply(SchemeOfRecruitment s, Input in) {
        s.setTitle(RecruitmentService.required(in.title(), "Enter the title of the scheme.", 200));
        if (in.designationId() == null) throw new BusinessException("Choose the designation the scheme applies to.");
        designations.findById(in.designationId()).orElseThrow(() -> new BusinessException("The designation does not exist."));
        if (in.gradeId() != null) grades.findById(in.gradeId()).orElseThrow(() -> new BusinessException("The grade does not exist."));
        s.setDesignationId(in.designationId());
        s.setGradeId(in.gradeId());
        s.setReferenceNo(RecruitmentService.required(in.referenceNo(), "Enter the official reference of the approved scheme.", 120));
        s.setApprovingBody(RecruitmentService.required(in.approvingBody(), "Enter who approved the scheme, for example the Commission.", 200));
        if (in.effectiveFrom() == null) throw new BusinessException("Enter the date from which the scheme applies.");
        s.setEffectiveFrom(in.effectiveFrom());
        s.setSummary(RecruitmentService.required(in.summary(),
                "Summarize the scheme: method of recruitment, qualifications, experience and age limits.", 20_000));
    }

    @Transactional
    public void attach(Long id, String fileName, byte[] content) {
        SchemeOfRecruitment s = editable(id);
        attachments.store(Attachment.OwnerType.SCHEME_OF_RECRUITMENT, id, s.getSorNo(), fileName, content);
    }

    @Transactional
    public void detach(Long id, Long fileId) {
        editable(id);
        attachments.delete(attachments.find(Attachment.OwnerType.SCHEME_OF_RECRUITMENT, id, fileId));
    }

    @Transactional
    public ResponseEntity<byte[]> download(Long id, Long fileId) {
        visible(id);
        return attachments.download(attachments.find(Attachment.OwnerType.SCHEME_OF_RECRUITMENT, id, fileId));
    }

    private List<String> problems(SchemeOfRecruitment s, int documents) {
        List<String> out = new ArrayList<>();
        if (documents == 0) out.add("Attach the approved scheme (PDF) before submitting it.");
        return out;
    }

    // ---- approval --------------------------------------------------------------------------------------------------------

    @Transactional
    public SchemeDto submit(Long id) {
        SchemeOfRecruitment s = editable(id);
        List<String> p = problems(s, attachmentRecords.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.SCHEME_OF_RECRUITMENT, id).size());
        if (!p.isEmpty()) throw new BusinessException(p);
        s.setStatus(SchemeOfRecruitment.Status.SUBMITTED);
        s.setSubmittedBy(CurrentUser.name());
        s.setSubmittedAt(Instant.now(clock));
        s.setDecidedBy(null);
        s.setDecidedAt(null);
        s.setDecisionRemarks(null);
        audit.record("SUBMIT", ENTITY, id, "Submitted scheme of recruitment " + s.getSorNo() + " for approval");
        workflow.start(new WorkflowService.Start(PROCESS, id, s.getSorNo(), s.getTitle(), null, new LinkedHashMap<>(), s.getCreatedBy()));
        return dto(s);
    }

    /** The final approval puts the scheme in force and supersedes the one it replaces. */
    @Transactional
    public SchemeDto approve(Long id, String remarks) {
        SchemeOfRecruitment s = decidable(id);
        if (!workflow.approve(PROCESS, id, remarks)) return dto(s);
        Instant now = Instant.now(clock);
        for (SchemeOfRecruitment old : schemes.findByDesignationIdAndStatus(s.getDesignationId(), SchemeOfRecruitment.Status.APPROVED)) {
            if (!Objects.equals(old.getGradeId(), s.getGradeId())) continue;
            old.setStatus(SchemeOfRecruitment.Status.SUPERSEDED);
            old.setSupersededBy(s.getId());
            old.setSupersededAt(now);
            audit.record("SUPERSEDE", ENTITY, old.getId(), "Scheme " + old.getSorNo() + " superseded by " + s.getSorNo());
        }
        schemes.flush();
        s.setStatus(SchemeOfRecruitment.Status.APPROVED);
        s.setDecidedBy(CurrentUser.name());
        s.setDecidedAt(now);
        s.setDecisionRemarks(RecruitmentService.trim(remarks));
        audit.record("APPROVE", ENTITY, id, "Approved scheme of recruitment " + s.getSorNo(), RecruitmentService.trim(remarks), null);
        return dto(s);
    }

    @Transactional
    public SchemeDto refuse(Long id, SchemeOfRecruitment.Status outcome, String remarks) {
        SchemeOfRecruitment s = decidable(id);
        if (RecruitmentService.trim(remarks) == null) throw new BusinessException("Enter remarks that explain the decision.");
        boolean returned = outcome == SchemeOfRecruitment.Status.RETURNED;
        workflow.refuse(PROCESS, id, returned ? WorkflowInstance.Status.RETURNED : WorkflowInstance.Status.REJECTED, remarks);
        s.setStatus(outcome);
        s.setDecidedBy(CurrentUser.name());
        s.setDecidedAt(Instant.now(clock));
        s.setDecisionRemarks(remarks.trim());
        audit.record(returned ? "RETURN" : "REJECT", ENTITY, id, (returned ? "Returned scheme " : "Rejected scheme ") + s.getSorNo(), remarks.trim(), null);
        return dto(s);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    SchemeOfRecruitment find(Long id) {
        return schemes.findById(id).orElseThrow(() -> new NotFoundException("Scheme of recruitment", id));
    }

    private SchemeOfRecruitment editable(Long id) {
        SchemeOfRecruitment s = find(id);
        if (!s.getStatus().editable()) {
            throw new BusinessException(s.getSorNo() + " can no longer be changed, because it is " + s.getStatus().name().toLowerCase() + ".");
        }
        return s;
    }

    private SchemeOfRecruitment decidable(Long id) {
        SchemeOfRecruitment s = find(id);
        if (s.getStatus() != SchemeOfRecruitment.Status.SUBMITTED) throw new BusinessException(s.getSorNo() + " is not waiting for approval.");
        return s;
    }

    /** Names of approved schemes, for showing on vacancies and adverts. */
    @Transactional(readOnly = true)
    public Map<Long, SchemeOfRecruitment> byId(List<Long> ids) {
        return schemes.findAllById(ids).stream().collect(Collectors.toMap(SchemeOfRecruitment::getId, s -> s));
    }
}
