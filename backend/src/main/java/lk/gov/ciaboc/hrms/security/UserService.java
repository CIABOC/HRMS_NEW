package lk.gov.ciaboc.hrms.security;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.EffectiveDated;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * People who use the HRMS. They sign in through the CIABOC SSO, which owns their accounts, roles and permissions
 * (SRS 3.4.5); the HRMS keeps no passwords. What stays here is the HRMS's own business: the employee record an account
 * belongs to, the official email for alerts, and the organizational units a person's work is limited to (SRS 3.4.4).
 */
@Service
@RequiredArgsConstructor
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final AppUserRepository users;
    private final UnitLimitRepository limits;
    private final AuditService audit;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    /** When set, an official email must be at this domain, for example ciaboc.gov.lk. */
    @Value("${hrms.mail.allowed-domain:}")
    private String emailDomain;

    /**
     * Records a sign-in through the SSO and returns the person's account. The account is found by the SSO's permanent ID;
     * an account from before the SSO is linked once, by its username (SSO guide, section 5). Names, email, role and
     * permissions are taken from the SSO every time.
     */
    @Transactional
    public AppUser signedIn(SsoPerson p) {
        if (p.subject() == null || p.subject().isBlank() || p.username() == null || p.username().isBlank()) {
            throw new BusinessException("The SSO did not say who signed in.");
        }
        Optional<AppUser> bySubject = users.findBySsoSubject(p.subject());
        Optional<AppUser> byName = users.findByUsernameIgnoreCase(p.username().trim());
        AppUser u = bySubject.or(() -> byName.filter(x -> x.getSsoSubject() == null)).orElseGet(AppUser::new);
        boolean created = u.getId() == null;
        boolean linked = !created && u.getSsoSubject() == null;
        // A username can change in the SSO. It cannot take one that the HRMS knows as somebody else's.
        if (byName.isPresent() && !byName.get().getId().equals(u.getId())) {
            if (created) {
                throw new BusinessException("The username " + p.username().trim() + " belongs to another person in the HRMS. Ask the HRMS administrator.");
            }
            log.warn("The SSO renamed {} to {}, which another HRMS account has; keeping the old username", u.getUsername(), p.username());
        } else {
            u.setUsername(p.username().trim());
        }
        u.setSsoSubject(p.subject());
        u.setDisplayName(p.name() == null || p.name().isBlank() ? u.getUsername() : p.name().trim());
        if (p.email() != null && !p.email().isBlank()) {
            try {
                u.setEmail(checkEmail(p.email(), u.getId()));
            } catch (BusinessException e) {
                log.warn("Keeping the HRMS email of {}: the one from the SSO is not usable ({})", u.getUsername(), e.getMessage());
            }
        }

        Set<Permission> granted = EnumSet.noneOf(Permission.class);
        List<String> unknown = new ArrayList<>();
        for (String code : p.permissions()) {
            Permission.fromCode(code).ifPresentOrElse(granted::add, () -> unknown.add(code));
        }
        if (!unknown.isEmpty()) log.info("Ignoring permissions the HRMS does not know for {}: {}", u.getUsername(), unknown);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("role", p.roleCode());
        details.put("permissions", granted.stream().map(Permission::code).sorted().toList());
        if (!created && (!Objects.equals(u.getSsoRoleCode(), p.roleCode()) || !u.getPermissions().equals(granted))) {
            details.put("roleBefore", u.getSsoRoleCode());
            details.put("permissionsBefore", u.getPermissions().stream().map(Permission::code).sorted().toList());
        }
        u.setSsoRoleCode(p.roleCode());
        u.setSsoRoleName(p.roleName() == null || p.roleName().isBlank() ? p.roleCode() : p.roleName().trim());
        u.getPermissions().clear();
        u.getPermissions().addAll(granted);
        u.setActive(true);
        u.setLastLoginAt(Instant.now());
        u.setAccessCheckedAt(Instant.now());
        users.saveAndFlush(u);
        audit.recordAs(u.getUsername(), "LOGIN", "User", u.getId(), created ? "Signed in through the SSO for the first time"
                : linked ? "Signed in through the SSO; linked to the account from before the SSO" : "Signed in through the SSO", null, details);
        return u;
    }

    /**
     * An account for someone who has not signed in yet, such as the fictional demo people. It is linked when a person with
     * this username first signs in through the SSO, and the SSO's role and permissions replace these then.
     */
    @Transactional
    public AppUser createUnlinked(String username, String displayName, String roleCode, String roleName, Set<Permission> permissions) {
        if (users.findByUsernameIgnoreCase(username).isPresent()) throw new BusinessException("There is already a user " + username + ".");
        AppUser u = new AppUser();
        u.setUsername(username);
        u.setDisplayName(displayName);
        u.setSsoRoleCode(roleCode);
        u.setSsoRoleName(roleName);
        u.getPermissions().addAll(permissions);
        users.saveAndFlush(u);
        audit.record("CREATE", "User", u.getId(), "Added " + username + ", to be linked at the first sign-in through the SSO", null,
                Map.of("role", roleCode, "permissions", permissions.stream().map(Permission::code).sorted().toList()));
        return u;
    }

    public static UsernamePasswordAuthenticationToken authentication(AppUser user, LocalDate date) {
        return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null,
                AuthorityUtils.createAuthorityList(user.authorities(date)));
    }

    /** The roles of people who have signed in, by code, with the name the SSO gives them. */
    @Transactional(readOnly = true)
    public Map<String, String> knownRoles() {
        Map<String, String> out = new TreeMap<>();
        for (AppUser u : users.findAll()) {
            if (u.getSsoRoleCode() != null) out.putIfAbsent(u.getSsoRoleCode().toUpperCase(Locale.ROOT), u.getSsoRoleName());
        }
        return out;
    }

    /** The official email for alerts, for people whose SSO account has none. The SSO's address replaces it at sign-in. */
    @Transactional
    public AppUser setEmail(Long userId, String email) {
        AppUser u = find(userId);
        String e = checkEmail(email, userId);
        if (!Objects.equals(e, u.getEmail())) {
            audit.record("UPDATE", "User", userId, "Changed the official email of " + u.getUsername(), null,
                    Map.of("emailBefore", String.valueOf(u.getEmail()), "email", String.valueOf(e)));
            u.setEmail(e);
        }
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

    /** Limits a person's unit-scoped permissions to a unit and the units below it, for a period (SRS 3.4.4). */
    @Transactional
    public UnitLimit addLimit(Long userId, Long unitId, LocalDate from, LocalDate lastDay, String reason) {
        AppUser u = find(userId);
        if (unitId == null || jdbc.queryForObject("select count(*) from org_unit where id = ?", Integer.class, unitId) == 0) {
            throw new NotFoundException("Organizational unit", unitId);
        }
        if (from == null) throw new BusinessException("Enter the first day.");
        if (reason == null || reason.isBlank()) throw new BusinessException("Enter the reason for the limit, for example the appointment letter.");
        LocalDate to = lastDay == null ? null : lastDay.plusDays(1);
        if (to != null && !to.isAfter(from)) throw new BusinessException("The last day cannot be before the first day.");
        for (UnitLimit l : u.getLimits()) {
            boolean overlaps = (l.getEffectiveTo() == null || l.getEffectiveTo().isAfter(from)) && (to == null || to.isAfter(l.getEffectiveFrom()));
            if (l.getUnitId().equals(unitId) && overlaps && !l.getEffectiveFrom().equals(l.getEffectiveTo())) {
                throw new BusinessException(u.getUsername() + " is already limited to this unit for part of this period.");
            }
        }
        UnitLimit l = new UnitLimit();
        l.setUserId(u.getId());
        l.setUnitId(unitId);
        l.setEffectiveFrom(from);
        l.setEffectiveTo(to);
        l.setReason(reason.trim());
        l.setAssignedBy(CurrentUser.name());
        limits.save(l);
        u.getLimits().add(0, l);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("unitId", unitId);
        details.put("from", from.toString());
        details.put("lastDay", lastDay == null ? null : lastDay.toString());
        audit.record("PERMISSION_CHANGE", "User", userId, "Limited " + u.getUsername() + " to an organizational unit", reason.trim(), details);
        return l;
    }

    /** Ends a limit after the given last day. The row stays as history. */
    @Transactional
    public void endLimit(Long userId, Long limitId, LocalDate lastDay, String reason) {
        AppUser u = find(userId);
        UnitLimit l = limits.findById(limitId).filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Unit limit", limitId));
        if (lastDay == null) throw new BusinessException("Enter the last day.");
        if (reason == null || reason.isBlank()) throw new BusinessException("Enter the reason for ending the limit.");
        LocalDate to = lastDay.plusDays(1);
        if (to.isBefore(l.getEffectiveFrom())) throw new BusinessException("The last day cannot be before the limit starts.");
        if (l.getEffectiveTo() != null && !to.isBefore(l.getEffectiveTo())) throw new BusinessException("The limit already ends by then.");
        // A future limit ended before it starts keeps an empty period, like other dated records.
        l.setEffectiveTo(to.isBefore(l.getEffectiveFrom()) ? l.getEffectiveFrom() : to);
        l.setEndedBy(CurrentUser.name());
        l.setEndedAt(Instant.now());
        l.setEndReason(reason.trim());
        audit.record("PERMISSION_CHANGE", "User", userId, "Ended a unit limit of " + u.getUsername() + " after "
                + lastDay.format(EffectiveDated.DISPLAY), reason.trim(), Map.of("limitId", limitId, "unitId", l.getUnitId()));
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

    private AppUser find(Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
    }

}
