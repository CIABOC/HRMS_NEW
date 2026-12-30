package lk.gov.ciaboc.hrms.security;

import java.util.Collection;
import java.util.List;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;

/**
 * A person as the CIABOC SSO describes them in the ID token of a sign-in.
 *
 * @param subject     the permanent ID of the account (claim "sub")
 * @param roleCode    the person's one role in the HRMS (first entry of the claim "roles"), such as ESTABLISHMENT_OFFICER
 * @param permissions the codes of every HRMS permission they hold, such as org.view
 */
public record SsoPerson(String subject, String username, String name, String email, String roleCode, String roleName,
        Collection<String> permissions) {

    public static SsoPerson of(OidcIdToken token) {
        List<String> roles = token.getClaimAsStringList("roles");
        List<String> permissions = token.getClaimAsStringList("permissions");
        return new SsoPerson(token.getSubject(), token.getClaimAsString("preferred_username"), token.getClaimAsString("name"),
                token.getClaimAsString("email"), roles == null || roles.isEmpty() ? null : roles.getFirst(), token.getClaimAsString("role_name"),
                permissions == null ? List.of() : permissions);
    }
}
