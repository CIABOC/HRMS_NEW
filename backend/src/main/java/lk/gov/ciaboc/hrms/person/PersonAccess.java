package lk.gov.ciaboc.hrms.person;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Whose personal file a user may open (SRS 3.4.4). A permission held for the whole Commission covers every file. A
 * permission held for a unit covers the employees who hold or cover a post in that unit or below it today, and the
 * spouse and dependants their files name. Candidates and former employees belong to no unit, so only users responsible
 * for the whole Commission see them.
 */
@Component
@RequiredArgsConstructor
public class PersonAccess {

    private final AccessScope scope;
    private final JdbcTemplate jdbc;

    /** The persons covered, or null for everyone. */
    public Set<Long> persons(Permission p) {
        Set<Long> units = scope.units(p);
        if (units == null) return null;
        if (units.isEmpty()) return Set.of();
        Set<Long> employeeIds = scope.employeesIn(units);
        if (employeeIds.isEmpty()) return Set.of();
        Long[] ids = employeeIds.toArray(Long[]::new);
        List<Long> staff = jdbc.queryForList("SELECT person_id FROM employee WHERE active AND id = ANY (?)", Long.class, (Object) ids);
        Set<Long> out = new HashSet<>(staff);
        if (!staff.isEmpty()) {
            out.addAll(jdbc.queryForList("SELECT related_person_id FROM person_relation WHERE person_id = ANY (?)", Long.class,
                    (Object) staff.toArray(Long[]::new)));
        }
        return out;
    }

    public boolean covers(Permission p, Long personId) {
        Set<Long> s = persons(p);
        return s == null || s.contains(personId);
    }

    public void require(Permission p, Long personId) {
        if (!covers(p, personId)) {
            throw new OutOfScopeException("This personal file belongs to someone outside the organizational units you are responsible for.");
        }
    }

    public void requireEverywhere(Permission p, String what) {
        scope.requireEverywhere(p, what);
    }
}
