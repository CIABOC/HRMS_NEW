package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Optional;
import java.util.Set;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final AppUserRepository users;
    private final SecurityContextRepository contexts;
    private final AuditService audit;

    public record LoginRequest(@NotBlank @Size(max = 200) String username, @NotBlank @Size(max = 200) String password) {}

    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {}

    public record Me(String username, String displayName, Set<String> permissions) {
        static Me of(AppUser u) {
            return new Me(u.getUsername(), u.getDisplayName(), u.permissionNames());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        Optional<AppUser> user = userService.login(body.username(), body.password());
        if (user.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                    "The username or password is not correct, or the account is locked or inactive."));
        }
        request.getSession(true);
        request.changeSessionId(); // prevents session fixation
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UserService.authentication(user.get()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return ResponseEntity.ok(Me.of(user.get()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        audit.record("LOGOUT", "User", null, "Signed out");
        request.getSession().invalidate();
        SecurityContextHolder.clearContext();
    }

    @GetMapping("/me")
    public Me me() {
        return Me.of(users.findByUsernameIgnoreCase(CurrentUser.name()).orElseThrow());
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody PasswordRequest body) {
        userService.changeOwnPassword(body.currentPassword(), body.newPassword());
    }
}
