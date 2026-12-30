package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

class SecurityTest extends IntegrationTest {

    private static final AtomicInteger N = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired Clock clock;

    private static String name(String prefix) {
        return prefix + N.incrementAndGet() + "_" + System.nanoTime() % 100000;
    }

    private ResultActions notify(String logoutToken) throws Exception {
        var request = post("/api/auth/backchannel-logout").contentType(MediaType.APPLICATION_FORM_URLENCODED);
        if (logoutToken != null) request.param("logout_token", logoutToken);
        return mvc.perform(request);
    }

    @Test
    void everythingNeedsASessionAndTheRightPermission() throws Exception {
        SecurityContextHolder.clearContext();
        mvc.perform(get("/api/org/snapshot")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/openapi")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

        // A request that really is waiting: whether the reader may decide it is the workflow's answer, not the status's.
        Long waiting = submitCadre(input("IT", 1, SEP, lk.gov.ciaboc.hrms.establishment.PostStatus.FROZEN, null));
        String username = name("reader");
        MockHttpSession reader = signIn(username, "VIEWER", Permission.ORG_VIEW, Permission.EXPORT);
        mvc.perform(get("/api/auth/me").session(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.roleName").value("Role VIEWER"))
                .andExpect(jsonPath("$.permissions").value(org.hamcrest.Matchers.containsInAnyOrder("ORG_VIEW", "EXPORT")))
                .andExpect(jsonPath("$.ssoUrl").value(SSO.url()));
        mvc.perform(get("/api/org/snapshot").session(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.units[?(@.code == 'IT')].nameEn").value("IT Division"));
        mvc.perform(get("/api/cadre/report.csv").session(reader)).andExpect(status().isOk());
        mvc.perform(get("/api/audit").session(reader)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").session(reader)).andExpect(status().isForbidden());
        mvc.perform(post("/api/org/change-sets").session(reader).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/cadre/requests/" + waiting + "/approve").session(reader).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        // Changes need the CSRF token too.
        mvc.perform(post("/api/auth/logout").session(reader)).andExpect(status().isForbidden());
    }

    @Test
    void signingInGoesToTheSsoWithPkce() throws Exception {
        MvcResult start = mvc.perform(get("/api/oauth2/authorization/sso")).andExpect(status().is3xxRedirection()).andReturn();
        String location = URLDecoder.decode(start.getResponse().getRedirectedUrl(), StandardCharsets.UTF_8);
        assertThat(location).startsWith(SSO.url() + "/oauth2/authorize?")
                .contains("response_type=code", "client_id=" + FakeSso.CLIENT_ID, "scope=openid profile email", "code_challenge_method=S256",
                        "code_challenge=", "nonce=", "state=", "redirect_uri=http://localhost/api/login/oauth2/code/sso");

        // Coming back with a state the HRMS did not send signs nobody in.
        mvc.perform(get("/api/login/oauth2/code/sso").param("code", "x").param("state", "forged"))
                .andExpect(redirectedUrl("/?signin=failed&error=authorization_request_not_found"));
    }

    @Test
    void theSsoGivesThePermissionsAtEachSignIn() throws Exception {
        String username = name("changing");
        signIn(username, "VIEWER", Permission.ORG_VIEW);
        // A permission of another application, or one the HRMS does not know, is ignored.
        Map<String, Object> claims = claims(username, "AUDITOR", Permission.ORG_VIEW, Permission.AUDIT_VIEW);
        claims.put("permissions", List.of("org.view", "audit.view", "files.view"));
        claims.put("email", username + "@ciaboc.gov.lk");
        MockHttpSession session = (MockHttpSession) signInWith(claims).getRequest().getSession(false);

        AppUser u = jdbcUser(username);
        assertThat(u.getPermissions()).containsExactlyInAnyOrder(Permission.ORG_VIEW, Permission.AUDIT_VIEW);
        assertThat(u.getSsoRoleCode()).isEqualTo("AUDITOR");
        assertThat(u.getEmail()).isEqualTo(username + "@ciaboc.gov.lk");
        assertThat(u.getAccessCheckedAt()).isNotNull();
        mvc.perform(get("/api/audit").session(session)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'LOGIN' and username = ?", Integer.class, username)).isEqualTo(2);
    }

    @Test
    void anAccountFromBeforeTheSsoIsLinkedByItsUsername() throws Exception {
        String username = name("legacy");
        Long before = users.createUnlinked(username, "Legacy", "VIEWER", "Viewer", java.util.Set.of(Permission.ORG_VIEW)).getId();
        signIn(username.toUpperCase(), "VIEWER", Permission.ORG_VIEW);
        AppUser linked = jdbcUser(username);
        assertThat(linked.getId()).isEqualTo(before);
        assertThat(linked.getSsoSubject()).isEqualTo("sub-" + username.toUpperCase());

        // Another SSO account with the same username is not given this one.
        Map<String, Object> other = claims(username, "VIEWER", Permission.ORG_VIEW);
        other.put("sub", "someone-else");
        assertThat(signInWith(other).getResponse().getRedirectedUrl()).isEqualTo("/?signin=refused");
    }

    @Test
    void theSsoEndsSessionsThroughANotification() throws Exception {
        String username = name("notified");
        Map<String, Object> first = claims(username, "VIEWER", Permission.ORG_VIEW);
        MockHttpSession one = (MockHttpSession) signInWith(first).getRequest().getSession(false);
        MockHttpSession two = signIn(username, "VIEWER", Permission.ORG_VIEW);
        MockHttpSession three = signIn(username, "VIEWER", Permission.ORG_VIEW);

        // Not valid: no token, not signed by the SSO, an ID token instead of a sign-out notification, for another application.
        notify(null).andExpect(status().isBadRequest());
        notify("not-a-token").andExpect(status().isBadRequest());
        Map<String, Object> notLogout = new HashMap<>(Map.of("sid", first.get("sid"), "events", Map.of(FakeSso.LOGOUT_EVENT, Map.of())));
        notify(SSO.sign(new HashMap<>(notLogout), new JOSEObjectType("logout+jwt"), FakeSso.CLIENT_ID,
                new RSAKeyGenerator(2048).keyID("test-key").generate())).andExpect(status().isBadRequest());
        notify(SSO.sign(new HashMap<>(notLogout), JOSEObjectType.JWT, FakeSso.CLIENT_ID, SSO.key())).andExpect(status().isBadRequest());
        notify(SSO.sign(new HashMap<>(notLogout), new JOSEObjectType("logout+jwt"), "another-app", SSO.key())).andExpect(status().isBadRequest());
        notify(SSO.sign(new HashMap<>(Map.of("sid", first.get("sid"))), new JOSEObjectType("logout+jwt"), FakeSso.CLIENT_ID, SSO.key()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/me").session(one)).andExpect(status().isOk());

        // With a sid: only that session ends.
        notify(SSO.logoutToken((String) first.get("sid"), "sub-" + username)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(one)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").session(two)).andExpect(status().isOk());

        // Without one: every session of the person.
        notify(SSO.logoutToken(null, "sub-" + username)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(two)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").session(three)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'LOGOUT' and username = ? and summary like '%by the SSO%'",
                Integer.class, username)).isEqualTo(2);
    }

    @Test
    void signingOutAlsoEndsTheSsoSession() throws Exception {
        MockHttpSession session = signIn(name("leaving"), "VIEWER", Permission.ORG_VIEW);
        String redirect = com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.redirect");
        assertThat(redirect).startsWith(SSO.url() + "/connect/logout?id_token_hint=ey")
                .endsWith("&post_logout_redirect_uri=http%3A%2F%2Flocalhost%2F");
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        // Without a session there is nothing to end here.
        mvc.perform(post("/api/auth/logout").with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.redirect").value("/"));
    }

    @Test
    void aUnitLimitAppliesAtOnceToTheUnitScopedPermissions() throws Exception {
        MockHttpSession admin = signIn(name("useradmin"), "SYSTEM_ADMIN", Permission.USER_ADMIN, Permission.AUDIT_VIEW);
        String officerName = name("divofficer");
        MockHttpSession officer = signIn(officerName, "ESTABLISHMENT_OFFICER", Permission.ORG_VIEW, Permission.ORG_EDIT, Permission.EXPORT);
        mvc.perform(get("/api/auth/me").session(officer)).andExpect(jsonPath("$.scopes").isEmpty());
        Long id = jdbcUser(officerName).getId();
        LocalDate today = LocalDate.now(clock);

        mvc.perform(post("/api/users/" + id + "/limits").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitId\":%d,\"from\":\"%s\",\"reason\":\"\"}".formatted(unit("IT"), today))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/users/" + id + "/limits").session(officer).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitId\":%d,\"from\":\"%s\",\"reason\":\"x\"}".formatted(unit("IT"), today))).andExpect(status().isForbidden());
        mvc.perform(post("/api/users/" + id + "/limits").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitId\":%d,\"from\":\"%s\",\"reason\":\"Appointed to the IT division\"}".formatted(unit("IT"), today)))
                .andExpect(status().isNoContent());

        // The open session is limited at once; permissions that are not about units stay whole-Commission.
        mvc.perform(get("/api/auth/me").session(officer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes.ORG_EDIT").doesNotExist())
                .andExpect(jsonPath("$.scopes.ORG_VIEW[0]").value(unit("IT")))
                .andExpect(jsonPath("$.scopes.EXPORT").doesNotExist());
        mvc.perform(get("/api/users").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == '%s')].limitedTo[0]".formatted(officerName)).value(unit("IT").intValue()));

        Long limit = jdbc.queryForObject("select id from unit_limit where user_id = ?", Long.class, id);
        mvc.perform(post("/api/users/" + id + "/limits/" + limit + "/end").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lastDay\":\"%s\",\"reason\":\"Moved to head office\"}".formatted(today.minusDays(1)))).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(officer)).andExpect(jsonPath("$.scopes").isEmpty());
        mvc.perform(get("/api/users/" + id + "/limits").session(admin)).andExpect(jsonPath("$[0].ended").value(true));
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'PERMISSION_CHANGE' and entity_id = ?", Integer.class, id))
                .isEqualTo(2);
    }

    @Test
    void administratorSeesPeopleTheirSignInsAndTheCodesForTheSso() throws Exception {
        MockHttpSession admin = signIn(name("admin"), "SYSTEM_ADMIN", Permission.USER_ADMIN, Permission.AUDIT_VIEW);
        mvc.perform(get("/api/users").session(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/users/permissions").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(FakeSso.CLIENT_ID))
                .andExpect(jsonPath("$.permissions[?(@.name == 'CADRE_EXCEPTION_APPROVE')].code").value("cadre.exception_approve"))
                .andExpect(jsonPath("$.permissions[?(@.name == 'EXPORT')].code").value("export"));
        Long id = jdbc.queryForObject("select id from app_user where sso_subject is not null order by id desc limit 1", Long.class);
        mvc.perform(get("/api/users/" + id + "/logins").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("LOGIN"));
        mvc.perform(get("/api/audit").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].action").exists());
    }

    @Test
    void auditRecordsCannotBeChanged() {
        person(name("audited"), "VIEWER", Permission.ORG_VIEW);
        assertThat(jdbc.queryForObject("select count(*) from audit_log", Integer.class)).isPositive();
        assertThatThrownBy(() -> jdbc.update("update audit_log set summary = 'x'")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from audit_log")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("truncate audit_log")).hasMessageContaining("append-only");
    }

    private AppUser jdbcUser(String username) {
        return appUsers.findByUsernameIgnoreCase(username).orElseThrow();
    }

    @Autowired lk.gov.ciaboc.hrms.security.AppUserRepository appUsers;
}
