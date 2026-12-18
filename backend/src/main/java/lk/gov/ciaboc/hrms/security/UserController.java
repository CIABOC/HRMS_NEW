package lk.gov.ciaboc.hrms.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('USER_ADMIN')")
public class UserController {

    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final UserService service;

    public record UserDto(Long id, String username, String displayName, boolean active, boolean locked, Instant lastLoginAt, List<String> roles) {
        static UserDto of(AppUser u) {
            return new UserDto(u.getId(), u.getUsername(), u.getDisplayName(), u.isActive(),
                    u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now()), u.getLastLoginAt(),
                    u.getRoles().stream().map(AppRole::getCode).sorted().toList());
        }
    }

    public record RoleDto(String code, String name, List<String> permissions) {}

    public record CreateUser(@NotBlank @Size(max = 80) String username, @NotBlank @Size(max = 160) String displayName,
            @NotBlank String password, @NotEmpty Set<String> roles) {}

    public record UpdateUser(@NotBlank @Size(max = 160) String displayName, @NotNull Boolean active, @NotEmpty Set<String> roles,
            String newPassword) {}

    @GetMapping
    public List<UserDto> list() {
        return users.findAll(Sort.by("username")).stream().map(UserDto::of).toList();
    }

    @GetMapping("/roles")
    public List<RoleDto> roles() {
        return roles.findAll(Sort.by("id")).stream()
                .map(r -> new RoleDto(r.getCode(), r.getName(), r.getPermissions().stream().map(Enum::name).sorted().toList())).toList();
    }

    @PostMapping
    public UserDto create(@Valid @RequestBody CreateUser b) {
        return UserDto.of(service.create(b.username(), b.displayName(), b.password(), b.roles()));
    }

    @PutMapping("/{id}")
    public UserDto update(@PathVariable Long id, @Valid @RequestBody UpdateUser b) {
        return UserDto.of(service.update(id, b.displayName(), b.active(), b.roles(), b.newPassword()));
    }
}
