package lk.gov.ciaboc.hrms.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Local accounts. SSO will replace only the password check; roles and permissions stay here (SRS 3.4.5). */
@Service
@RequiredArgsConstructor
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final int MIN_PASSWORD = 10;

    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    @Value("${hrms.security.max-failed-logins}")
    private int maxFailedLogins;
    @Value("${hrms.security.lock-minutes}")
    private long lockMinutes;
    @Value("${hrms.security.initial-admin-password}")
    private String initialAdminPassword;

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    @Transactional
    public void createFirstAdministrator() {
        if (users.count() > 0) return;
        String password = initialAdminPassword;
        if (password.isBlank()) {
            byte[] b = new byte[15];
            new SecureRandom().nextBytes(b);
            password = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
            log.warn("Created user 'admin' with generated password: {}  -- change it after signing in.", password);
        }
        create("admin", "System Administrator", password, Set.of("SYSTEM_ADMIN"));
    }

    /** Empty when the credentials are wrong, or the account is inactive or locked. The caller must not say which. */
    @Transactional
    public Optional<AppUser> login(String username, String password) {
        Optional<AppUser> found = users.findByUsernameIgnoreCase(username.trim());
        if (found.isEmpty()) {
            encoder.encode("unknown-user"); // same work as for a real account, so timing reveals nothing
            audit.recordAs("anonymous", "LOGIN_FAILED", "User", null, "Failed sign-in for an unknown username", null, null);
            return Optional.empty();
        }
        AppUser user = found.get();
        boolean locked = user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now());
        boolean matches = encoder.matches(password, user.getPasswordHash());
        if (!matches || locked || !user.isActive()) {
            if (!matches && !locked) {
                user.setFailedLogins(user.getFailedLogins() + 1);
                if (user.getFailedLogins() >= maxFailedLogins) {
                    user.setLockedUntil(Instant.now().plus(Duration.ofMinutes(lockMinutes)));
                    user.setFailedLogins(0);
                }
            }
            String why = !user.isActive() ? "account inactive" : locked ? "account locked" : "wrong password";
            audit.recordAs(user.getUsername(), "LOGIN_FAILED", "User", user.getId(), "Failed sign-in: " + why, null, null);
            return Optional.empty();
        }
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(Instant.now());
        audit.recordAs(user.getUsername(), "LOGIN", "User", user.getId(), "Signed in", null, null);
        return Optional.of(user);
    }

    public static UsernamePasswordAuthenticationToken authentication(AppUser user) {
        return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null,
                AuthorityUtils.createAuthorityList(user.permissionNames()));
    }

    @Transactional
    public AppUser create(String username, String displayName, String password, Set<String> roleCodes) {
        checkPassword(password);
        if (users.findByUsernameIgnoreCase(username.trim()).isPresent()) {
            throw new BusinessException("The username '" + username.trim() + "' is already in use.");
        }
        AppUser u = new AppUser();
        u.setUsername(username.trim());
        u.setDisplayName(displayName.trim());
        u.setPasswordHash(encoder.encode(password));
        u.setRoles(resolve(roleCodes));
        users.save(u);
        audit.record("CREATE", "User", u.getId(), "Created user " + u.getUsername(), null, Map.of("roles", List.copyOf(roleCodes)));
        return u;
    }

    @Transactional
    public AppUser update(Long id, String displayName, boolean active, Set<String> roleCodes, String newPassword) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        if (u.getUsername().equalsIgnoreCase(CurrentUser.name()) && (!active || !roleCodes.contains("SYSTEM_ADMIN"))) {
            throw new BusinessException("You cannot deactivate yourself or remove your own administrator role.");
        }
        boolean reset = newPassword != null && !newPassword.isBlank();
        Map<String, Object> details = Map.of(
                "rolesBefore", u.getRoles().stream().map(AppRole::getCode).sorted().toList(),
                "rolesAfter", roleCodes.stream().sorted().toList(),
                "activeBefore", u.isActive(), "activeAfter", active, "passwordReset", reset);
        u.setDisplayName(displayName.trim());
        u.setActive(active);
        u.setRoles(resolve(roleCodes));
        if (reset) {
            checkPassword(newPassword);
            u.setPasswordHash(encoder.encode(newPassword));
            u.setLockedUntil(null);
            u.setFailedLogins(0);
        }
        audit.record("PERMISSION_CHANGE", "User", id, "Updated user " + u.getUsername(), null, details);
        return u;
    }

    @Transactional
    public void changeOwnPassword(String current, String next) {
        AppUser u = users.findByUsernameIgnoreCase(CurrentUser.name()).orElseThrow();
        if (!encoder.matches(current, u.getPasswordHash())) throw new BusinessException("The current password is not correct.");
        checkPassword(next);
        u.setPasswordHash(encoder.encode(next));
        audit.record("PASSWORD_CHANGE", "User", u.getId(), "Changed own password");
    }

    private Set<AppRole> resolve(Set<String> codes) {
        List<AppRole> found = roles.findByCodeIn(codes);
        if (found.size() != codes.size()) throw new BusinessException("One of the selected roles does not exist.");
        return new HashSet<>(found);
    }

    private static void checkPassword(String p) {
        // bcrypt cannot use more than 72 bytes, so longer input is refused rather than silently cut.
        if (p.length() < MIN_PASSWORD || p.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException("The password must have at least " + MIN_PASSWORD + " and at most 72 characters.");
        }
    }
}
