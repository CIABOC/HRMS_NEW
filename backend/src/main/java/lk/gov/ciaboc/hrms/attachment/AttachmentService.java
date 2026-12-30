package lk.gov.ciaboc.hrms.attachment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/** Stores supporting documents in the database, so that they share its backup and access control. */
@Service
@RequiredArgsConstructor
public class AttachmentService {

    private final AttachmentRepository repository;
    private final AuditService audit;

    public Attachment store(Attachment.OwnerType type, Long ownerId, String ownerNo, String fileName, byte[] content) {
        return storeAs(CurrentUser.name(), type, ownerId, ownerNo, fileName, content);
    }

    /** For files sent by someone who is not signed in, such as an applicant's CV. */
    public Attachment storeAs(String uploadedBy, Attachment.OwnerType type, Long ownerId, String ownerNo, String fileName, byte[] content) {
        Attachment a = new Attachment();
        a.setOwnerType(type);
        a.setOwnerId(ownerId);
        a.setFileName(cleanName(fileName));
        a.setContentType(detectType(content));
        a.setContent(content);
        a.setSizeBytes(content.length);
        a.setSha256(sha256(content));
        a.setUploadedBy(uploadedBy);
        repository.save(a);
        audit.recordAs(uploadedBy, "DOCUMENT_UPLOAD", "Attachment", a.getId(), "Attached " + a.getFileName() + " to " + ownerNo, null, null);
        return a;
    }

    /** Looks the document up under its owner, so that one permission check covers both. */
    public Attachment find(Attachment.OwnerType type, Long ownerId, Long id) {
        return repository.findById(id).filter(a -> a.getOwnerType() == type && a.getOwnerId().equals(ownerId))
                .orElseThrow(() -> new NotFoundException("Document", id));
    }

    public ResponseEntity<byte[]> download(Attachment a) {
        audit.record("DOCUMENT_VIEW", "Attachment", a.getId(), "Opened " + a.getFileName());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(a.getFileName(), StandardCharsets.UTF_8).build().toString())
                .body(a.getContent());
    }

    public void delete(Attachment a) {
        repository.delete(a);
        audit.record("DELETE", "Attachment", a.getId(), "Removed document " + a.getFileName() + " (SHA-256 " + a.getSha256() + ")");
    }

    /** Trusts the bytes, not the name or the browser's claim. */
    private static String detectType(byte[] c) {
        if (startsWith(c, '%', 'P', 'D', 'F', '-')) return "application/pdf";
        if (startsWith(c, 0x89, 'P', 'N', 'G')) return "image/png";
        if (startsWith(c, 0xFF, 0xD8, 0xFF)) return "image/jpeg";
        throw new BusinessException("Only PDF, PNG and JPEG documents can be attached.");
    }

    private static boolean startsWith(byte[] c, int... prefix) {
        if (c.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if ((c[i] & 0xFF) != prefix[i]) return false;
        return true;
    }

    private static String cleanName(String name) {
        String n = name == null ? "" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"]", "").trim();
        if (n.isEmpty()) return "document";
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    private static String sha256(byte[] c) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
