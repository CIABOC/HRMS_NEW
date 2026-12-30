package lk.gov.ciaboc.hrms.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import lk.gov.ciaboc.hrms.audit.AuditLogRepository;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * The people who have signed in to the HRMS. Their accounts, roles and permissions are managed in the CIABOC SSO; here the
 * administrator links them to employee records, sets the email for alerts, and limits their work to units (SRS 3.4.4).
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('USER_ADMIN')")
public class UserController {

    private final AppUserRepository users;
    private final UserService service;
    private final AuditLogRepository auditLog;
    private final SsoSettings sso;
    private final Clock clock;

    /**
     * roleCode/roleName/permissions: as the SSO gave them at the last sign-in (accessCheckedAt; null while they are the
     * ones carried over from before the SSO). limitedTo: the units the unit-scoped permissions are limited to today.
     */
    public record UserDto(Long id, String username, String displayName, boolean active, boolean linkedToSso, Instant lastLoginAt,
            Instant accessCheckedAt, String roleCode, String roleName, List<String> permissions, List<Long> limitedTo, Long employeeId,
            String email) {}

    public record LimitDto(Long id, Long unitId, LocalDate from, LocalDate lastDay, boolean current, boolean ended, String reason,
            String assignedBy, Instant assignedAt, String endedBy, Instant endedAt, String endReason) {}

    public record LoginDto(Instant at, String action, String summary, String ipAddress) {}

    /** code: as it is defined in the SSO, such as org.view. */
    public record PermissionDto(String name, String code, String module, String action, String description, boolean unitScoped) {}

    /** What the SSO administrator registers for the HRMS. */
    public record SsoDto(String url, String clientId, List<PermissionDto> permissions) {}

    public record LimitInput(@NotNull Long unitId, @NotNull LocalDate from, LocalDate lastDay, @NotBlank @Size(max = 2000) String reason) {}

    public record EndInput(@NotNull LocalDate lastDay, @NotBlank @Size(max = 2000) String reason) {}

    public record LinkInput(Long employeeId) {}

    public record EmailInput(@Size(max = 254) String email) {}

    private UserDto dto(AppUser u) {
        LocalDate today = LocalDate.now(clock);
        return new UserDto(u.getId(), u.getUsername(), u.getDisplayName(), u.isActive(), u.getSsoSubject() != null, u.getLastLoginAt(),
                u.getAccessCheckedAt(), u.getSsoRoleCode(), u.getSsoRoleName(),
                u.getPermissions().stream().sorted().map(Permission::name).toList(),
                u.limitsOn(today).stream().map(UnitLimit::getUnitId).distinct().toList(), u.getEmployeeId(), u.getEmail());
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<UserDto> list() {
        return users.findAll(Sort.by("username")).stream().map(this::dto).toList();
    }

    /** The HRMS's permissions with the codes to define in the SSO. */
    @GetMapping("/permissions")
    public SsoDto permissions() {
        return new SsoDto(sso.url(), sso.clientId(), Arrays.stream(Permission.values())
                .sorted(Comparator.comparing(Permission::code))
                .map(p -> new PermissionDto(p.name(), p.code(), p.module(), p.action(), p.description(), p.unitScoped())).toList());
    }

    @PutMapping("/{id}/email")
    @Transactional
    public UserDto email(@PathVariable Long id, @Valid @RequestBody EmailInput in) {
        return dto(service.setEmail(id, in.email()));
    }

    @GetMapping("/{id}/limits")
    @Transactional(readOnly = true)
    public List<LimitDto> limits(@PathVariable Long id) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        LocalDate today = LocalDate.now(clock);
        return u.getLimits().stream().map(l -> new LimitDto(l.getId(), l.getUnitId(), l.getEffectiveFrom(),
                l.getEffectiveTo() == null || l.getEffectiveTo().equals(l.getEffectiveFrom()) ? null : l.getEffectiveTo().minusDays(1),
                l.inForceOn(today), !l.reaches(today) || l.getEffectiveFrom().equals(l.getEffectiveTo()), l.getReason(), l.getAssignedBy(),
                l.getAssignedAt(), l.getEndedBy(), l.getEndedAt(), l.getEndReason())).toList();
    }

    @PostMapping("/{id}/limits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void limit(@PathVariable Long id, @Valid @RequestBody LimitInput in) {
        service.addLimit(id, in.unitId(), in.from(), in.lastDay(), in.reason());
    }

    @PostMapping("/{id}/limits/{limitId}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable Long id, @PathVariable Long limitId, @Valid @RequestBody EndInput in) {
        service.endLimit(id, limitId, in.lastDay(), in.reason());
    }

    @PutMapping("/{id}/employee")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void link(@PathVariable Long id, @RequestBody LinkInput in) {
        service.linkEmployee(id, in.employeeId());
    }

    /** The last 100 sign-ins and sign-outs (SRS 3.4.1 "maintain login history"). */
    @GetMapping("/{id}/logins")
    @Transactional(readOnly = true)
    public List<LoginDto> logins(@PathVariable Long id) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        return auditLog.logins(u.getUsername(), PageRequest.of(0, 100)).stream()
                .map(a -> new LoginDto(a.getOccurredAt(), a.getAction(), a.getSummary(), a.getIpAddress())).toList();
    }
}
