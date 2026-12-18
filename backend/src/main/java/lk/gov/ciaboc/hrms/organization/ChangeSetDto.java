package lk.gov.ciaboc.hrms.organization;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.common.RequestStatus;

public record ChangeSetDto(Long id, String changeNo, String title, LocalDate effectiveDate, String reason, String referenceNo,
        RequestStatus status, String createdBy, Instant createdAt, String submittedBy, Instant submittedAt, String decidedBy,
        Instant decidedAt, String decisionRemarks, List<Item> items, List<String> issues, List<AttachmentRepository.Info> attachments) {

    public record Item(Long id, ChangeType type, Long targetId, String target, Long fromId, String from, Long toId, String to, UnitData unit) {}

    public record Summary(Long id, String changeNo, String title, LocalDate effectiveDate, RequestStatus status, String createdBy,
            Instant createdAt, String submittedBy, Instant submittedAt, String decidedBy, Instant decidedAt, long itemCount) {}
}
