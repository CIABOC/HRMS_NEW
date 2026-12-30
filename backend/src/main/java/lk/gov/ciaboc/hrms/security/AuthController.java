package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AppUserRepository users;
    private final AuditService audit;
    private final SsoSettings sso;
    private final SsoSessions sessions;
    private final JwtDecoder signOutNotifications;
    private final Clock clock;

    /**
     * scopes: for each permission held only in some units, the ids of those units (the units below them are included too).
     * ssoUrl: the SSO, where people manage their own account and password.
     */
    public record Me(String username, String displayName, String roleName, Set<String> permissions, Map<String, Set<Long>> scopes,
            String ssoUrl) {
        static Me of(AppUser u, LocalDate today, String ssoUrl) {
            Map<String, Set<Long>> scopes = new TreeMap<>();
            u.grants(today).forEach((p, units) -> {
                if (!units.isEmpty()) scopes.put(p.name(), units);
            });
            return new Me(u.getUsername(), u.getDisplayName(), u.getSsoRoleName(), u.permissionNames(today), scopes, ssoUrl);
        }
    }

    /** redirect: where the browser goes next, to sign out of the SSO too. */
    public record SignedOut(String redirect) {}

    @GetMapping("/me")
    public Me me() {
        return Me.of(users.findByUsernameIgnoreCase(CurrentUser.name()).orElseThrow(), LocalDate.now(clock), sso.url());
    }

    /**
     * Ends the HRMS session, then the browser goes to the SSO to end its session too: otherwise the next person at the
     * computer would be signed in again as the previous one (SSO guide, section 6).
     */
    @PostMapping("/logout")
    public SignedOut logout(HttpServletRequest request) {
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        HttpSession session = request.getSession(false);
        String idToken = session == null ? null : (String) session.getAttribute(SsoSettings.ID_TOKEN);
        if (who != null && who.isAuthenticated() && !(who instanceof AnonymousAuthenticationToken)) {
            Long id = users.findByUsernameIgnoreCase(who.getName()).map(AppUser::getId).orElse(null);
            audit.record("LOGOUT", "User", id, "Signed out");
        }
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        return new SignedOut(idToken == null ? "/" : sso.endSessionUrl(idToken, request));
    }

    /**
     * Called by the SSO, server to server, when a session there ends: the person signed out in another application, an
     * administrator ended the session, or changed the person's role. Ends the HRMS sessions that belong to it.
     */
    @PostMapping(path = "/backchannel-logout", consumes = "application/x-www-form-urlencoded")
    public ResponseEntity<Void> signedOutElsewhere(@RequestParam(name = "logout_token", required = false) String token) {
        if (token == null || token.isBlank()) return ResponseEntity.badRequest().build();
        Jwt notification;
        try {
            notification = signOutNotifications.decode(token);
        } catch (BadJwtException notValid) {
            log.warn("Ignored a sign-out notification that is not valid: {}", notValid.getMessage());
            return ResponseEntity.badRequest().build();
        } catch (JwtException cannotCheck) {
            // For example, the keys of the SSO could not be fetched. The SSO may try again.
            log.warn("Could not check a sign-out notification: {}", cannotCheck.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        String sid = notification.getClaimAsString("sid");
        String subject = notification.getSubject();
        if (sid == null && subject == null) return ResponseEntity.badRequest().build();
        List<String> ended = sessions.end(sid, subject);
        for (String username : ended) {
            Long id = users.findByUsernameIgnoreCase(username).map(AppUser::getId).orElse(null);
            audit.recordAs(username, "LOGOUT", "User", id, "Signed out by the SSO", null, null);
        }
        return ResponseEntity.ok().build();
    }
}
