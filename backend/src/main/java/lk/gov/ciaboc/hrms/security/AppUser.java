package lk.gov.ciaboc.hrms.security;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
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
    private Instant createdAt = Instant.now();

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "app_user_role", joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<AppRole> roles = new HashSet<>();

    public Set<String> permissionNames() {
        return roles.stream().flatMap(r -> r.getPermissions().stream()).map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
