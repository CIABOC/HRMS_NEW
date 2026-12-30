package lk.gov.ciaboc.hrms.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String username;
    private String displayName;
    private String passwordHash;
    private boolean active = true;
    private int failedLogins;
    private Instant lockedUntil;
    private Instant lastLoginAt;
    private String ssoSubject;
    /** The employee this account belongs to, if any. */
    private Long employeeId;
    /** Official email, for alerts. */
    private String email;
    private Instant createdAt = Instant.now();

    /** Read-only here: assignments are written through their own repository. */
    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "user_id", insertable = false, updatable = false)
    @OrderBy("effectiveFrom DESC, id DESC")
    private List<RoleAssignment> assignments = new ArrayList<>();

    /** Assignments in force on the date, of roles that are active. */
    public List<RoleAssignment> current(LocalDate date) {
        return assignments.stream().filter(a -> a.inForceOn(date) && a.getRole().isActive()).toList();
    }

    public Set<String> permissionNames(LocalDate date) {
        return grants(date).keySet().stream().map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Each permission held on the date, with the units it is limited to; an empty set means the whole Commission.
     * A permission that is not unit-scoped is only granted by assignments to the whole Commission.
     */
    public Map<Permission, Set<Long>> grants(LocalDate date) {
        Map<Permission, Set<Long>> out = new EnumMap<>(Permission.class);
        Set<Permission> everywhere = EnumSet.noneOf(Permission.class);
        for (RoleAssignment a : current(date)) {
            for (Permission p : a.getRole().getPermissions()) {
                if (a.getUnitId() == null) {
                    everywhere.add(p);
                } else if (p.unitScoped()) {
                    out.computeIfAbsent(p, k -> new TreeSet<>()).add(a.getUnitId());
                }
            }
        }
        everywhere.forEach(p -> out.put(p, Set.of()));
        return out;
    }

    /** Spring Security authorities: one per permission, plus a marker for each unit a permission is limited to. */
    public List<String> authorities(LocalDate date) {
        List<String> out = new ArrayList<>();
        grants(date).forEach((p, units) -> {
            out.add(p.name());
            units.forEach(u -> out.add(p.inUnit(u)));
        });
        return out;
    }

    public List<String> roleCodes(LocalDate date) {
        return current(date).stream().map(a -> a.getRole().getCode()).distinct().sorted().toList();
    }
}
