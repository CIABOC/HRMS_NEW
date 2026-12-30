package lk.gov.ciaboc.hrms.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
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
    private final RoleAssignmentRepository assignments;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final java.time.Clock clock;
    /** When set, an official email must be at this domain, for example ciaboc.gov.lk. */
    @Value("${hrms.mail.allowed-domain:}")
    private String emailDomain;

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

    public static UsernamePasswordAuthenticationToken authentication(AppUser user, LocalDate date) {
        return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null,
                AuthorityUtils.createAuthorityList(user.authorities(date)));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    @Transactional
    public AppUser create(String username, String displayName, String password, Set<String> roleCodes, String email) {
        AppUser u = create(username, displayName, password, roleCodes);
        u.setEmail(checkEmail(email, u.getId()));
        return u;
    }

    @Transactional
    public AppUser create(String username, String displayName, String password, Set<String> roleCodes) {
        checkPassword(password);
        if (users.findByUsernameIgnoreCase(username.trim()).isPresent()) {
            throw new BusinessException("The username '" + username.trim() + "' is already in use.");
        }
        Set<AppRole> chosen = resolve(roleCodes);
        AppUser u = new AppUser();
        u.setUsername(username.trim());
        u.setDisplayName(displayName.trim());
        u.setPasswordHash(encoder.encode(password));
        users.saveAndFlush(u);
        for (AppRole r : chosen) addAssignment(u, r, null, today(), null, "Assigned when the account was created");
        audit.record("CREATE", "User", u.getId(), "Created user " + u.getUsername(), null, Map.of("roles", List.copyOf(roleCodes)));
        return u;
    }

    /**
     * Updates the account. The roles are the ones held for the whole Commission from today: newly ticked roles start
     * today, unticked ones end today. Assignments limited to a unit or dated otherwise are managed one by one.
     */
    @Transactional
    public AppUser update(Long id, String displayName, boolean active, Set<String> roleCodes, String newPassword, String email) {
        AppUser u = find(id);
        String newEmail = checkEmail(email, id);
        if (!Objects.equals(newEmail, u.getEmail())) {
            audit.record("UPDATE", "User", id, "Changed the official email of " + u.getUsername(), null,
                    Map.of("emailBefore", String.valueOf(u.getEmail()), "email", String.valueOf(newEmail)));
            u.setEmail(newEmail);
        }
        boolean self = u.getUsername().equalsIgnoreCase(CurrentUser.name());
        if (self && (!active || !roleCodes.contains("SYSTEM_ADMIN"))) {
            throw new BusinessException("You cannot deactivate yourself or remove your own administrator role.");
        }
        Set<AppRole> chosen = resolve(roleCodes);
        boolean reset = newPassword != null && !newPassword.isBlank();
        List<String> before = wholeCommissionRoles(u);
        Map<String, Object> details = Map.of(
                "rolesBefore", before, "rolesAfter", roleCodes.stream().sorted().toList(),
                "activeBefore", u.isActive(), "activeAfter", active, "passwordReset", reset);
        u.setDisplayName(displayName.trim());
        u.setActive(active);
        LocalDate today = today();
        for (RoleAssignment a : List.copyOf(u.getAssignments())) {
            if (a.getUnitId() == null && a.reaches(today) && chosen.stream().noneMatch(r -> r.getId().equals(a.getRole().getId()))) {
                close(a, today, "Role removed from the account");
            }
        }
        for (AppRole r : chosen) {
            if (!before.contains(r.getCode())) addAssignment(u, r, null, today, null, "Role added to the account");
        }
        if (reset) {
            checkPassword(newPassword);
            u.setPasswordHash(encoder.encode(newPassword));
            u.setLockedUntil(null);
            u.setFailedLogins(0);
        }
        audit.record("PERMISSION_CHANGE", "User", id, "Updated user " + u.getUsername(), null, details);
        return u;
    }

    /** An official email for alerts: blank means none. */
    private String checkEmail(String email, Long userId) {
        if (email == null || email.isBlank()) return null;
        String e = email.trim().toLowerCase(Locale.ROOT);
        if (e.length() > 254 || !e.matches("^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}$")) throw new BusinessException("Enter a valid email address.");
        if (emailDomain != null && !emailDomain.isBlank() && !e.endsWith("@" + emailDomain.trim().toLowerCase(Locale.ROOT))) {
            throw new BusinessException("Use the official address at " + emailDomain.trim() + ".");
        }
        boolean taken = users.findAll().stream().anyMatch(u -> !u.getId().equals(userId) && e.equalsIgnoreCase(u.getEmail()));
        if (taken) throw new BusinessException("Another user already has this email address.");
        return e;
    }

    /** Roles held for the whole Commission today or from a later date. */
    public List<String> wholeCommissionRoles(AppUser u) {
        LocalDate today = today();
        return u.getAssignments().stream().filter(a -> a.getUnitId() == null && a.reaches(today))
                .map(a -> a.getRole().getCode()).distinct().sorted().toList();
    }

    /** Gives a role for a period, optionally only within one unit (SRS 3.4.2, 3.4.4). Acting responsibilities are dated assignments. */
    @Transactional
    public RoleAssignment assign(Long userId, String roleCode, Long unitId, LocalDate from, LocalDate lastDay, String reason) {
        AppUser u = find(userId);
        AppRole role = resolve(Set.of(roleCode)).iterator().next();
        if (unitId != null) {
            if (jdbc.queryForObject("select count(*) from org_unit where id = ?", Integer.class, unitId) == 0) {
                throw new NotFoundException("Organizational unit", unitId);
            }
            if (role.getPermissions().stream().noneMatch(Permission::unitScoped)) {
                throw new BusinessException("None of the permissions of " + role.getName() + " can be limited to a unit. Assign it for the whole Commission.");
            }
        }
        if (reason == null || reason.isBlank()) throw new BusinessException("Enter the reason for the assignment, for example the appointment letter.");
        LocalDate to = lastDay == null ? null : lastDay.plusDays(1);
        if (to != null && !to.isAfter(from)) throw new BusinessException("The last day cannot be before the first day.");
        for (RoleAssignment a : u.getAssignments()) {
            boolean same = a.getRole().getId().equals(role.getId()) && Objects.equals(a.getUnitId(), unitId);
            boolean overlaps = (a.getEffectiveTo() == null || a.getEffectiveTo().isAfter(from)) && (to == null || to.isAfter(a.getEffectiveFrom()));
            if (same && overlaps && !a.getEffectiveFrom().equals(a.getEffectiveTo())) {
                throw new BusinessException(u.getUsername() + " already holds " + role.getName() + " for part of this period.");
            }
        }
        RoleAssignment a = addAssignment(u, role, unitId, from, to, reason.trim());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("role", role.getCode());
        details.put("unitId", unitId);
        details.put("from", from.toString());
        details.put("lastDay", lastDay == null ? null : lastDay.toString());
        audit.record("PERMISSION_CHANGE", "User", userId, "Assigned role " + role.getName() + " to " + u.getUsername(), reason.trim(), details);
        return a;
    }

    /** Ends an assignment after the given last day. The row stays as history. */
    @Transactional
    public void endAssignment(Long userId, Long assignmentId, LocalDate lastDay, String reason) {
        AppUser u = find(userId);
        RoleAssignment a = assignments.findById(assignmentId).filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Role assignment", assignmentId));
        if (reason == null || reason.isBlank()) throw new BusinessException("Enter the reason for ending the assignment.");
        LocalDate to = lastDay.plusDays(1);
        if (to.isBefore(a.getEffectiveFrom())) throw new BusinessException("The last day cannot be before the assignment starts.");
        if (a.getEffectiveTo() != null && !to.isBefore(a.getEffectiveTo())) throw new BusinessException("The assignment already ends by then.");
        if (u.getUsername().equalsIgnoreCase(CurrentUser.name()) && a.getRole().isBuiltIn() && a.getUnitId() == null) {
            throw new BusinessException("You cannot end your own administrator role.");
        }
        close(a, to, reason.trim());
        audit.record("PERMISSION_CHANGE", "User", userId, "Ended role " + a.getRole().getName() + " of " + u.getUsername()
                + " after " + lastDay.format(EffectiveDated.DISPLAY), reason.trim(), Map.of("assignmentId", assignmentId));
    }

    /** Links the account to the employee it belongs to, or unlinks it. */
    @Transactional
    public void linkEmployee(Long userId, Long employeeId) {
        AppUser u = find(userId);
        if (employeeId != null) {
            if (jdbc.queryForObject("select count(*) from employee where id = ?", Integer.class, employeeId) == 0) {
                throw new NotFoundException("Employee", employeeId);
            }
            users.findByEmployeeId(employeeId).filter(o -> !o.getId().equals(userId)).ifPresent(o -> {
                throw new BusinessException("That employee is already linked to the account " + o.getUsername() + ".");
            });
        }
        Long before = u.getEmployeeId();
        u.setEmployeeId(employeeId);
        Map<String, Object> details = new HashMap<>();
        details.put("before", before);
        details.put("after", employeeId);
        audit.record("UPDATE", "User", userId, "Linked " + u.getUsername() + " to an employee record", null, details);
    }

    private RoleAssignment addAssignment(AppUser u, AppRole role, Long unitId, LocalDate from, LocalDate to, String reason) {
        RoleAssignment a = new RoleAssignment();
        a.setUserId(u.getId());
        a.setRole(role);
        a.setUnitId(unitId);
        a.setEffectiveFrom(from);
        a.setEffectiveTo(to);
        a.setReason(reason);
        a.setAssignedBy(CurrentUser.name());
        assignments.save(a);
        u.getAssignments().add(0, a);
        return a;
    }

    /** A future assignment ended before it starts keeps an empty period, like other dated records. */
    private void close(RoleAssignment a, LocalDate to, String reason) {
        a.setEffectiveTo(to.isBefore(a.getEffectiveFrom()) ? a.getEffectiveFrom() : to);
        a.setEndedBy(CurrentUser.name());
        a.setEndedAt(Instant.now());
        a.setEndReason(reason);
    }

    private AppUser find(Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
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
        found.stream().filter(r -> !r.isActive()).findFirst().ifPresent(r -> {
            throw new BusinessException("The role " + r.getName() + " is inactive.");
        });
        return new HashSet<>(found);
    }

    private static void checkPassword(String p) {
        // bcrypt cannot use more than 72 bytes, so longer input is refused rather than silently cut.
        if (p.length() < MIN_PASSWORD || p.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException("The password must have at least " + MIN_PASSWORD + " and at most 72 characters.");
        }
    }
}
