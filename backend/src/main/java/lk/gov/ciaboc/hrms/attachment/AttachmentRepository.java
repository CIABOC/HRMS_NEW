package lk.gov.ciaboc.hrms.attachment;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    /** Everything except the file content. */
    record Info(Long id, String fileName, String contentType, long sizeBytes, String uploadedBy, Instant uploadedAt) {}

    List<Info> findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType ownerType, Long ownerId);

    boolean existsByOwnerTypeAndOwnerId(Attachment.OwnerType ownerType, Long ownerId);
}
