package lk.gov.ciaboc.hrms.security;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Organizational access control (SRS 3.4.4): a permission held through a role assignment limited to a unit applies to
 * that unit and every unit below it in the structure in force today.
 */
@Component
@RequiredArgsConstructor
public class AccessScope {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Null when the current user holds the permission for the whole Commission; otherwise the units it covers. */
    public Set<Long> units(Permission p) {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null) return Set.of();
        return units(a.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList(), p);
    }

    /** As {@link #units(Permission)}, for any set of authorities. */
    public Set<Long> units(Collection<String> authorities, Permission p) {
        if (!authorities.contains(p.name())) return Set.of();
        String prefix = "UNIT:" + p.name() + ":";
        List<Long> roots = authorities.stream().filter(s -> s.startsWith(prefix)).map(s -> Long.valueOf(s.substring(prefix.length()))).toList();
        return roots.isEmpty() ? null : below(roots);
    }

    public boolean everywhere(Permission p) {
        return units(p) == null;
    }

    public boolean covers(Permission p, Long unitId) {
        Set<Long> u = units(p);
        return u == null || (unitId != null && u.contains(unitId));
    }

    public void require(Permission p, Long unitId, String what) {
        if (!covers(p, unitId)) throw new OutOfScopeException(what + " is outside the organizational units you are responsible for.");
    }

    /** For actions that are not tied to one unit, such as registering someone who is not posted anywhere yet. */
    public void requireEverywhere(Permission p, String what) {
        if (!everywhere(p)) throw new OutOfScopeException("Only users responsible for the whole Commission can " + what + ".");
    }

    /** The units and every unit below them today. */
    public Set<Long> below(Collection<Long> roots) {
        if (roots.isEmpty()) return Set.of();
        LocalDate d = LocalDate.now(clock);
        String seeds = roots.stream().map(id -> "(" + id.longValue() + "::bigint)").collect(Collectors.joining(","));
        return new HashSet<>(jdbc.queryForList("""
                WITH RECURSIVE cur AS (
                    SELECT unit_id, parent_id FROM org_unit_version WHERE effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)),
                t(id) AS (SELECT * FROM (VALUES %s) AS s (id) UNION SELECT c.unit_id FROM cur c JOIN t ON c.parent_id = t.id)
                SELECT id FROM t""".formatted(seeds), Long.class, d, d));
    }

    /** The unit and every unit above it today, nearest first. */
    public List<Long> upwards(Long unitId) {
        List<Long> out = new ArrayList<>();
        if (unitId == null) return out;
        LocalDate d = LocalDate.now(clock);
        Map<Long, Long> parents = new HashMap<>();
        jdbc.query("SELECT unit_id, parent_id FROM org_unit_version WHERE effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
                rs -> {
                    long parent = rs.getLong(2);
                    parents.put(rs.getLong(1), rs.wasNull() ? null : parent);
                }, d, d);
        for (Long u = unitId; u != null && !out.contains(u); u = parents.get(u)) out.add(u);
        return out;
    }

    /** The units of the posts each employee holds or covers today. */
    public Map<Long, Set<Long>> unitsOfEmployees() {
        LocalDate d = LocalDate.now(clock);
        Map<Long, Set<Long>> out = new HashMap<>();
        jdbc.query("""
                SELECT o.employee_id, v.unit_id FROM post_occupancy o JOIN post_version v ON v.post_id = o.post_id
                WHERE o.effective_from <= ? AND (o.effective_to IS NULL OR o.effective_to > ?)
                  AND v.effective_from <= ? AND (v.effective_to IS NULL OR v.effective_to > ?)""",
                rs -> {
                    out.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getLong(2));
                }, d, d, d, d);
        return out;
    }

    /** Employees who hold or cover a post in one of the units today. */
    public Set<Long> employeesIn(Set<Long> units) {
        return unitsOfEmployees().entrySet().stream().filter(e -> e.getValue().stream().anyMatch(units::contains))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
    }
}
