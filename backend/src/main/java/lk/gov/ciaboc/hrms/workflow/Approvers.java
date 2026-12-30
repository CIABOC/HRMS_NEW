package lk.gov.ciaboc.hrms.workflow;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.AppUserRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.UnitLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Who may decide a workflow task (SRS 3.22): by permission, role, designation or named account, optionally only within
 * the request's unit, either directly or as the delegate of such a person. Nobody decides a request they prepared.
 */
@Component
@RequiredArgsConstructor
class Approvers {

    private final AccessScope scope;
    private final AppUserRepository users;
    private final WorkflowDelegationRepository delegations;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    static boolean prepared(String username, WorkflowInstance i) {
        return username.equalsIgnoreCase(i.getStartedBy()) || (i.getPreparedBy() != null && username.equalsIgnoreCase(i.getPreparedBy()));
    }

    /**
     * Whether the signed-in user may decide the task: null if not, "" on their own authority, otherwise the name of the
     * person whose delegated authority they use.
     */
    String authorityOfCurrentUser(WorkflowStep step, WorkflowTask task, WorkflowInstance i) {
        String me = CurrentUser.name();
        if (prepared(me, i)) return null;
        if (direct(me, currentAuthorities(), step, task, i)) return "";
        LocalDate today = LocalDate.now(clock);
        for (WorkflowDelegation d : delegations.activeForDelegate(me)) {
            if (!d.inForceOn(today) || !d.covers(i.getProcessCode()) || prepared(d.getDelegator(), i)) continue;
            Optional<AppUser> delegator = users.findByUsernameIgnoreCase(d.getDelegator()).filter(AppUser::isActive);
            if (delegator.isPresent() && direct(delegator.get().getUsername(), delegator.get().authorities(today), step, task, i)) {
                return delegator.get().getUsername();
            }
        }
        return null;
    }

    /** Everyone who could decide the task now, directly or by delegation: for notifications and to show who it waits for. */
    List<String> eligible(WorkflowStep step, WorkflowTask task, WorkflowInstance i) {
        LocalDate today = LocalDate.now(clock);
        Set<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (AppUser u : users.findAll()) {
            if (!u.isActive() || prepared(u.getUsername(), i)) continue;
            if (!direct(u.getUsername(), u.authorities(today), step, task, i)) continue;
            out.add(u.getUsername());
            for (WorkflowDelegation d : delegations.activeForDelegator(u.getUsername())) {
                if (d.inForceOn(today) && d.covers(i.getProcessCode()) && !prepared(d.getDelegate(), i)) out.add(d.getDelegate());
            }
        }
        return List.copyOf(out);
    }

    private boolean direct(String username, Collection<String> authorities, WorkflowStep step, WorkflowTask task, WorkflowInstance i) {
        if (task.getAssignedUser() != null) return username.equalsIgnoreCase(task.getAssignedUser());
        boolean unitOnly = step.getUnitRule() == WorkflowStep.UnitRule.SUBJECT_UNIT;
        return switch (step.getApproverType()) {
            case USER -> username.equalsIgnoreCase(step.getApproverValue());
            case PERMISSION -> byPermission(authorities, Permission.valueOf(step.getApproverValue()), unitOnly, i.getUnitId());
            case ROLE -> byRole(username, step.getApproverValue(), unitOnly, i.getUnitId());
            case DESIGNATION -> byDesignation(username, step.getApproverValue(), unitOnly, i.getUnitId());
        };
    }

    private boolean byPermission(Collection<String> authorities, Permission p, boolean unitOnly, Long unitId) {
        if (!authorities.contains(p.name())) return false;
        if (!unitOnly) return true;
        Set<Long> units = scope.units(authorities, p);
        return units == null || (unitId != null && units.contains(unitId));
    }

    /** Holds the role the SSO gave; with the unit rule, also limited to no units or to the request's unit or one above it. */
    private boolean byRole(String username, String roleCode, boolean unitOnly, Long unitId) {
        Optional<AppUser> user = users.findByUsernameIgnoreCase(username).filter(AppUser::isActive);
        if (user.isEmpty() || !user.get().holdsRole(roleCode)) return false;
        if (!unitOnly) return true;
        List<Long> limits = user.get().limitsOn(LocalDate.now(clock)).stream().map(UnitLimit::getUnitId).toList();
        return limits.isEmpty() || (unitId != null && scope.below(limits).contains(unitId));
    }

    /** The holder or acting holder of a post of the designation; with the unit rule, a post in the request's unit or above it. */
    private boolean byDesignation(String username, String designationCode, boolean unitOnly, Long unitId) {
        LocalDate d = LocalDate.now(clock);
        List<Long> postUnits = jdbc.queryForList("""
                SELECT v.unit_id FROM app_user u
                JOIN post_occupancy o ON o.employee_id = u.employee_id
                JOIN post p ON p.id = o.post_id
                JOIN designation g ON g.id = p.designation_id
                JOIN post_version v ON v.post_id = p.id AND v.effective_from <= ? AND (v.effective_to IS NULL OR v.effective_to > ?)
                WHERE lower(u.username) = lower(?) AND u.active AND upper(g.code) = upper(?)
                  AND o.effective_from <= ? AND (o.effective_to IS NULL OR o.effective_to > ?)""", Long.class, d, d, username, designationCode, d, d);
        if (postUnits.isEmpty()) return false;
        if (!unitOnly || unitId == null) return true;
        List<Long> chain = scope.upwards(unitId);
        return postUnits.stream().anyMatch(chain::contains);
    }

    private static List<String> currentAuthorities() {
        var a = SecurityContextHolder.getContext().getAuthentication();
        return a == null ? List.of() : a.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }
}
