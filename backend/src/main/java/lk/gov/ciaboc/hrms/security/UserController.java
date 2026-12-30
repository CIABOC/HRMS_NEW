package lk.gov.ciaboc.hrms.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lk.gov.ciaboc.hrms.audit.AuditLogRepository;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('USER_ADMIN')")
public class UserController {

    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final UserService service;
    private final AuditLogRepository auditLog;
    private final Clock clock;

    /** roles: held for the whole Commission today or later; currentRoles: every role in force today, unit-limited ones included. */
    public record UserDto(Long id, String username, String displayName, boolean active, boolean locked, Instant lastLoginAt, List<String> roles,
            List<String> currentRoles, Long employeeId, String email) {}

    public record RoleDto(String code, String name, List<String> permissions) {}

    public record AssignmentDto(Long id, String roleCode, String roleName, Long unitId, LocalDate from, LocalDate lastDay, boolean current,
            boolean ended, String reason, String assignedBy, Instant assignedAt, String endedBy, Instant endedAt, String endReason) {}

    public record LoginDto(Instant at, String action, String summary, String ipAddress) {}

    public record CreateUser(@NotBlank @Size(max = 80) String username, @NotBlank @Size(max = 160) String displayName,
            @NotBlank String password, @NotEmpty Set<String> roles, String email) {}

    public record UpdateUser(@NotBlank @Size(max = 160) String displayName, @NotNull Boolean active, @NotNull Set<String> roles,
            String newPassword, String email) {}

    public record AssignInput(@NotBlank String roleCode, Long unitId, @NotNull LocalDate from, LocalDate lastDay,
            @NotBlank @Size(max = 2000) String reason) {}

    public record EndInput(@NotNull LocalDate lastDay, @NotBlank @Size(max = 2000) String reason) {}

    public record LinkInput(Long employeeId) {}

    private UserDto dto(AppUser u) {
        LocalDate today = LocalDate.now(clock);
        return new UserDto(u.getId(), u.getUsername(), u.getDisplayName(), u.isActive(),
                u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now()), u.getLastLoginAt(),
                service.wholeCommissionRoles(u), u.roleCodes(today), u.getEmployeeId(), u.getEmail());
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<UserDto> list() {
        return users.findAll(Sort.by("username")).stream().map(this::dto).toList();
    }

    /** Active roles that can be given to users. Kept here for the user form; /api/roles manages them. */
    @GetMapping("/roles")
    public List<RoleDto> roles() {
        return roles.findAll(Sort.by("id")).stream().filter(AppRole::isActive)
                .map(r -> new RoleDto(r.getCode(), r.getName(), r.getPermissions().stream().map(Enum::name).sorted().toList())).toList();
    }

    @PostMapping
    public UserDto create(@Valid @RequestBody CreateUser b) {
        return dto(service.create(b.username(), b.displayName(), b.password(), b.roles(), b.email()));
    }

    @PutMapping("/{id}")
    public UserDto update(@PathVariable Long id, @Valid @RequestBody UpdateUser b) {
        return dto(service.update(id, b.displayName(), b.active(), b.roles(), b.newPassword(), b.email()));
    }

    @GetMapping("/{id}/assignments")
    @Transactional(readOnly = true)
    public List<AssignmentDto> assignments(@PathVariable Long id) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        LocalDate today = LocalDate.now(clock);
        return u.getAssignments().stream().map(a -> new AssignmentDto(a.getId(), a.getRole().getCode(), a.getRole().getName(), a.getUnitId(),
                a.getEffectiveFrom(), a.getEffectiveTo() == null || a.getEffectiveTo().equals(a.getEffectiveFrom()) ? null : a.getEffectiveTo().minusDays(1),
                a.inForceOn(today), !a.reaches(today) || a.getEffectiveFrom().equals(a.getEffectiveTo()), a.getReason(), a.getAssignedBy(),
                a.getAssignedAt(), a.getEndedBy(), a.getEndedAt(), a.getEndReason())).toList();
    }

    @PostMapping("/{id}/assignments")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assign(@PathVariable Long id, @Valid @RequestBody AssignInput in) {
        service.assign(id, in.roleCode(), in.unitId(), in.from(), in.lastDay(), in.reason());
    }

    @PostMapping("/{id}/assignments/{assignmentId}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable Long id, @PathVariable Long assignmentId, @Valid @RequestBody EndInput in) {
        service.endAssignment(id, assignmentId, in.lastDay(), in.reason());
    }

    @PutMapping("/{id}/employee")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void link(@PathVariable Long id, @RequestBody LinkInput in) {
        service.linkEmployee(id, in.employeeId());
    }

    /** The last 100 sign-ins, failed sign-ins and sign-outs (SRS 3.4.1 "maintain login history"). */
    @GetMapping("/{id}/logins")
    @Transactional(readOnly = true)
    public List<LoginDto> logins(@PathVariable Long id) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        return auditLog.logins(u.getUsername(), PageRequest.of(0, 100)).stream()
                .map(a -> new LoginDto(a.getOccurredAt(), a.getAction(), a.getSummary(), a.getIpAddress())).toList();
    }
}
