package lk.gov.ciaboc.hrms.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;

/**
 * A person who has used the HRMS. The CIABOC SSO owns the account itself: its password, its role and its permissions.
 * This row links the person's records to them, keeps what the SSO said at the last sign-in, and holds what is the
 * HRMS's own business: the employee record and the units the person's work is limited to.
 */
@Entity
@Getter
@Setter
public class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** From the SSO, updated at every sign-in. Records name their author by it. */
    private String username;
    private String displayName;
    /** Kept so that records of people who have left still name them. */
    private boolean active = true;
    private Instant lastLoginAt;
    /** The permanent ID of the account in the SSO (claim "sub"). Empty until the person first signs in through it. */
    private String ssoSubject;
    /** The employee this account belongs to, if any. */
    private Long employeeId;
    /** Official email, for alerts. From the SSO when it has one. */
    private String email;
    private Instant createdAt = Instant.now();
    /** The person's role in the HRMS, as the SSO gave it at the last sign-in. */
    private String ssoRoleCode;
    private String ssoRoleName;
    /** When the SSO last confirmed the permissions; null while they are the ones carried over from before the SSO. */
    private Instant accessCheckedAt;

    /** The permissions the SSO gave at the last sign-in. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "app_user_permission", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "permission")
    @Enumerated(EnumType.STRING)
    private Set<Permission> permissions = new HashSet<>();

    /** Read-only here: limits are written through their own repository. */
    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "user_id", insertable = false, updatable = false)
    @OrderBy("effectiveFrom DESC, id DESC")
    private List<UnitLimit> limits = new ArrayList<>();

    public List<UnitLimit> limitsOn(LocalDate date) {
        return limits.stream().filter(l -> l.inForceOn(date)).toList();
    }

    public boolean holdsRole(String roleCode) {
        return ssoRoleCode != null && ssoRoleCode.equalsIgnoreCase(roleCode);
    }

    public Set<String> permissionNames(LocalDate date) {
        return grants(date).keySet().stream().map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Each permission held on the date, with the units it is limited to; an empty set means the whole Commission. A person
     * limited to units holds every unit-scoped permission only there; the other permissions concern the whole Commission.
     */
    public Map<Permission, Set<Long>> grants(LocalDate date) {
        Set<Long> units = limitsOn(date).stream().map(UnitLimit::getUnitId).collect(Collectors.toCollection(TreeSet::new));
        Map<Permission, Set<Long>> out = new EnumMap<>(Permission.class);
        for (Permission p : permissions) out.put(p, p.unitScoped() ? units : Set.of());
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
}
