package lk.gov.ciaboc.hrms.establishment;

import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.cadre.CadreLedger;
import lk.gov.ciaboc.hrms.common.*;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records who occupies which post, and keeps postings within the approved cadre. */
@Service
@RequiredArgsConstructor
public class EstablishmentService {

    private static final String ENTITY = "Posting";

    private final PostRepository posts;
    private final PostVersionRepository postVersions;
    private final PostOccupancyRepository occupancies;
    private final EmployeeRepository employees;
    private final CadreLedger ledger;
    private final AuditService audit;
    private final OfficialRecordLock lock;
    private final AccessScope scope;

    public record Movement(Long employeeId, MovementType type, LocalDate effectiveFrom, LocalDate lastDay, String authority,
            String referenceNo, String remarks, String exceptionReason) {}

    @Transactional
    public PostOccupancy record(Long postId, Movement in) {
        lock.acquire();
        Post post = posts.findById(postId).orElseThrow(() -> new NotFoundException("Post", postId));
        Employee employee = employees.findById(in.employeeId()).orElseThrow(() -> new NotFoundException("Employee", in.employeeId()));
        LocalDate from = in.effectiveFrom();
        Basis basis = in.type().basis();
        if (!employee.isActive()) throw new BusinessException(employee.getNameWithInitials() + " is marked inactive.");
        if (in.lastDay() != null && in.lastDay().isBefore(from)) throw new BusinessException("The last day cannot be before the start date.");

        PostVersion version = latest(post);
        scope.require(Permission.ESTABLISHMENT_EDIT, version.getUnitId(), "Post " + post.getPostNo());
        if (version.getEffectiveFrom().isAfter(from)) {
            throw new BusinessException("Post " + post.getPostNo() + " was created or changed on " + show(version.getEffectiveFrom())
                    + ". The posting cannot start before that date.");
        }
        if (version.getStatus() == PostStatus.ABOLISHED) throw new BusinessException("Post " + post.getPostNo() + " has been abolished.");
        if (version.getStatus() == PostStatus.FROZEN && basis != Basis.PERMANENT) {
            throw new BusinessException("Post " + post.getPostNo() + " is frozen, so it cannot be covered.");
        }
        for (PostOccupancy o : occupancies.findReaching(List.of(postId), from)) {
            boolean overlaps = in.lastDay() == null || !o.getEffectiveFrom().isAfter(in.lastDay());
            if (!overlaps) continue;
            if (o.getBasis() == basis) {
                throw new BusinessException("Post " + post.getPostNo() + " is already held by " + name(o.getEmployeeId()) + " from "
                        + show(o.getEffectiveFrom()) + (o.lastDay() == null ? "" : " to " + show(o.lastDay())) + ".");
            }
            if (o.getEmployeeId().equals(employee.getId())) {
                throw new BusinessException(employee.getNameWithInitials() + " already holds or covers this post in that period.");
            }
        }

        String exception = null;
        if (basis == Basis.PERMANENT) {
            releaseCurrentPost(employee, in);
            CadreLedger.Line line = new CadreLedger.Line(post.getDesignationId(), post.getGradeId(), version.getUnitId());
            long filled = ledger.filledFrom(line, from);
            int approved = ledger.approved(line);
            boolean frozen = version.getStatus() == PostStatus.FROZEN;
            if (filled + 1 > approved || frozen) {
                exception = requireException(in, frozen, filled, approved, version.getUnitId());
                if (frozen) {
                    version.supersedeFrom(from, "Post " + post.getPostNo());
                    postVersions.save(PostVersion.of(postId, version.getUnitId(), version.getReportsToId(), PostStatus.ACTIVE, from,
                            "Exceptional appointment", CurrentUser.name()));
                }
            }
        }

        PostOccupancy o = new PostOccupancy();
        o.setPostId(postId);
        o.setEmployeeId(employee.getId());
        o.setMovement(in.type());
        o.setBasis(basis);
        o.setEffectiveFrom(from);
        o.setEffectiveTo(in.lastDay() == null ? null : in.lastDay().plusDays(1));
        o.setAuthority(in.authority().trim());
        o.setReferenceNo(trim(in.referenceNo()));
        o.setRemarks(trim(in.remarks()));
        o.setExceptionReason(exception);
        o.setCreatedBy(CurrentUser.name());
        occupancies.saveAndFlush(o);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("postNo", post.getPostNo());
        details.put("employeeNo", employee.getEmployeeNo());
        details.put("from", from.toString());
        details.put("lastDay", in.lastDay() == null ? null : in.lastDay().toString());
        details.put("authority", o.getAuthority());
        details.put("referenceNo", o.getReferenceNo());
        audit.record(exception == null ? in.type().name() : in.type().name() + "_EXCEPTION", ENTITY, o.getId(),
                words(in.type()) + " of " + employee.getNameWithInitials() + " to post " + post.getPostNo() + " from " + show(from),
                exception, details);
        return o;
    }

    private String requireException(Movement in, boolean frozen, long filled, int approved, Long unitId) {
        String why = frozen ? "This post is frozen, because it is no longer in the approved cadre."
                : "This would fill " + (filled + 1) + " posts where " + approved + " are approved.";
        if (!scope.covers(Permission.ESTABLISHMENT_EXCEPTION, unitId)) {
            throw new BusinessException(why + " Only a user with the exception permission can record it.");
        }
        if (trim(in.exceptionReason()) == null) throw new BusinessException(why + " Enter the reason for the authorized exception.");
        return in.exceptionReason().trim();
    }

    /** A transfer or promotion ends the employee's current permanent posting the day before the new one starts. */
    private void releaseCurrentPost(Employee employee, Movement in) {
        List<PostOccupancy> current = occupancies.findPermanentReaching(employee.getId(), in.effectiveFrom());
        String who = employee.getNameWithInitials();
        if (in.type() == MovementType.APPOINTMENT) {
            if (!current.isEmpty()) {
                throw new BusinessException(who + " already holds post " + postNo(current.getFirst().getPostId())
                        + ". Record a transfer or promotion instead.");
            }
            return;
        }
        if (current.isEmpty()) throw new BusinessException(who + " holds no post on that date. Record an appointment instead.");
        if (current.size() > 1) throw new BusinessException(who + " already has a later posting recorded. Choose a later date.");
        PostOccupancy old = current.getFirst();
        if (!old.getEffectiveFrom().isBefore(in.effectiveFrom())) {
            throw new BusinessException(who + " only starts in post " + postNo(old.getPostId()) + " on " + show(old.getEffectiveFrom())
                    + ". Choose a later date.");
        }
        old.setEffectiveTo(in.effectiveFrom());
        old.setEndReason(in.type() == MovementType.TRANSFER ? EndReason.TRANSFER : EndReason.PROMOTION);
        occupancies.flush();
        freezeIfExcess(old.getPostId(), in.effectiveFrom());
    }

    @Transactional
    public PostOccupancy end(Long occupancyId, LocalDate lastDay, EndReason reason, String remarks) {
        lock.acquire();
        PostOccupancy o = occupancies.findById(occupancyId).orElseThrow(() -> new NotFoundException("Posting", occupancyId));
        Post post = posts.findById(o.getPostId()).orElseThrow();
        scope.require(Permission.ESTABLISHMENT_EDIT, latest(post).getUnitId(), "Post " + post.getPostNo());
        if (lastDay.isBefore(o.getEffectiveFrom())) {
            throw new BusinessException("The last day cannot be before the posting started on " + show(o.getEffectiveFrom()) + ".");
        }
        if (o.getEndReason() != null) throw new BusinessException("The end of this posting is already recorded.");
        LocalDate before = o.lastDay();
        o.setEffectiveTo(lastDay.plusDays(1));
        o.setEndReason(reason);
        if (trim(remarks) != null) o.setRemarks(o.getRemarks() == null ? remarks.trim() : o.getRemarks() + "\n" + remarks.trim());
        occupancies.flush();
        if (o.getBasis() == Basis.PERMANENT) freezeIfExcess(o.getPostId(), lastDay.plusDays(1));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("lastDayBefore", before == null ? null : before.toString());
        details.put("lastDay", lastDay.toString());
        details.put("reason", reason.name());
        audit.record("END_POSTING", ENTITY, occupancyId, name(o.getEmployeeId()) + " leaves post " + postNo(o.getPostId()) + " after "
                + show(lastDay), trim(remarks), details);
        return o;
    }

    /** When a holder kept by exception leaves, the post above the approved number does not become a vacancy. */
    private void freezeIfExcess(Long postId, LocalDate from) {
        Post post = posts.findById(postId).orElseThrow();
        PostVersion v = latest(post);
        CadreLedger.Line line = new CadreLedger.Line(post.getDesignationId(), post.getGradeId(), v.getUnitId());
        if (v.getStatus() != PostStatus.ACTIVE || ledger.activePosts(line).size() <= ledger.approved(line)) return;
        v.supersedeFrom(from, "Post " + post.getPostNo());
        postVersions.saveAndFlush(PostVersion.of(postId, v.getUnitId(), v.getReportsToId(), PostStatus.FROZEN, from,
                "Above approved cadre when the holder left", CurrentUser.name()));
        audit.record("FREEZE", "POST", postId, "Post " + post.getPostNo() + " was frozen, because it is above the approved cadre");
    }

    private PostVersion latest(Post post) {
        return postVersions.findByPostIdAndEffectiveToIsNull(post.getId()).orElseThrow();
    }

    private String name(Long employeeId) {
        return employees.findById(employeeId).map(Employee::getNameWithInitials).orElse("?");
    }

    private String postNo(Long postId) {
        return posts.findById(postId).map(Post::getPostNo).orElse("?");
    }

    private static String show(LocalDate d) {
        return d.format(EffectiveDated.DISPLAY);
    }

    private static String words(MovementType t) {
        String s = t.name().replace('_', ' ').toLowerCase();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
