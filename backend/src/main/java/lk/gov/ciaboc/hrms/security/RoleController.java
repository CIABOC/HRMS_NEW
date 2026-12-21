package lk.gov.ciaboc.hrms.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Roles are data: administrators create them and choose their permissions (SRS 3.4.2, 3.4.3). */
@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('USER_ADMIN')")
public class RoleController {

    private final AppRoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final AuditService audit;
    private final Clock clock;

    public record PermissionDto(String code, String module, String action, String description, boolean unitScoped) {}

    public record RoleDto(Long id, String code, String name, String description, boolean active, boolean builtIn, List<String> permissions,
            long holders) {}

    public record RoleInput(@NotBlank @Size(max = 50) @Pattern(regexp = "[A-Za-z0-9_]+", message = "may only contain letters, digits and _") String code,
            @NotBlank @Size(max = 120) String name, @Size(max = 2000) String description, boolean active, @NotNull Set<String> permissions) {}

    @GetMapping("/permissions")
    public List<PermissionDto> permissions() {
        return Arrays.stream(Permission.values())
                .map(p -> new PermissionDto(p.name(), p.module(), p.action(), p.description(), p.unitScoped())).toList();
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<RoleDto> list() {
        LocalDate today = LocalDate.now(clock);
        return roles.findAll(Sort.by("name")).stream().map(r -> dto(r, today)).toList();
    }

    @PostMapping
    @Transactional
    public RoleDto create(@Valid @RequestBody RoleInput in) {
        String code = in.code().trim().toUpperCase();
        if (!roles.findByCodeIn(Set.of(code)).isEmpty()) throw new BusinessException("The role code " + code + " is already in use.");
        AppRole r = new AppRole();
        r.setCode(code);
        apply(r, in);
        roles.saveAndFlush(r);
        audit.record("CREATE", "Role", r.getId(), "Created role " + r.getName(), null, Map.of("permissions", sorted(r)));
        return dto(r, LocalDate.now(clock));
    }

    @PutMapping("/{id}")
    @Transactional
    public RoleDto update(@PathVariable Long id, @Valid @RequestBody RoleInput in) {
        AppRole r = roles.findById(id).orElseThrow(() -> new NotFoundException("Role", id));
        if (!r.getCode().equalsIgnoreCase(in.code().trim())) throw new BusinessException("The code of a role cannot be changed.");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("permissionsBefore", sorted(r));
        details.put("activeBefore", r.isActive());
        apply(r, in);
        if (r.isBuiltIn() && (!r.isActive() || !r.getPermissions().contains(Permission.USER_ADMIN))) {
            throw new BusinessException(r.getName() + " is built in: it must stay active and keep the user administration permission.");
        }
        details.put("permissionsAfter", sorted(r));
        details.put("activeAfter", r.isActive());
        audit.record("PERMISSION_CHANGE", "Role", id, "Updated role " + r.getName(), null, details);
        return dto(r, LocalDate.now(clock));
    }

    private void apply(AppRole r, RoleInput in) {
        Set<Permission> perms = EnumSet.noneOf(Permission.class);
        for (String p : in.permissions()) {
            try {
                perms.add(Permission.valueOf(p));
            } catch (IllegalArgumentException e) {
                throw new BusinessException("Unknown permission " + p + ".");
            }
        }
        r.setName(in.name().trim());
        r.setDescription(in.description() == null || in.description().isBlank() ? null : in.description().trim());
        r.setActive(in.active());
        r.setPermissions(perms);
    }

    private RoleDto dto(AppRole r, LocalDate today) {
        long holders = assignments.findByRoleId(r.getId()).stream().filter(a -> a.inForceOn(today)).map(RoleAssignment::getUserId).distinct().count();
        return new RoleDto(r.getId(), r.getCode(), r.getName(), r.getDescription(), r.isActive(), r.isBuiltIn(), sorted(r), holders);
    }

    private static List<String> sorted(AppRole r) {
        return r.getPermissions().stream().map(Enum::name).sorted().toList();
    }
}
