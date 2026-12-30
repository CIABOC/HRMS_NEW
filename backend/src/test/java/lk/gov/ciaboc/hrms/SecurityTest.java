package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Set;
import lk.gov.ciaboc.hrms.security.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

class SecurityTest extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserService users;

    private MockHttpSession signIn(String username, String password) throws Exception {
        SecurityContextHolder.clearContext();
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    @Test
    void everythingNeedsASessionAndTheRightPermission() throws Exception {
        SecurityContextHolder.clearContext();
        mvc.perform(get("/api/org/snapshot")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/openapi")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden()); // no CSRF token

        // A request that really is waiting: whether the reader may decide it is the workflow's answer, not the status's.
        Long waiting = submitCadre(input("IT", 1, SEP, lk.gov.ciaboc.hrms.establishment.PostStatus.FROZEN, null));
        SecurityContextHolder.clearContext();
        users.create("reader", "Reader", "reader-pass-1", Set.of("VIEWER"));
        MockHttpSession reader = signIn("reader", "reader-pass-1");
        mvc.perform(get("/api/org/snapshot").session(reader)).andExpect(status().isOk())
                .andExpect(jsonPath("$.units[?(@.code == 'IT')].nameEn").value("IT Division"));
        mvc.perform(get("/api/cadre/report.csv").session(reader)).andExpect(status().isOk());
        mvc.perform(get("/api/audit").session(reader)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").session(reader)).andExpect(status().isForbidden());
        mvc.perform(post("/api/org/change-sets").session(reader).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/cadre/requests/" + waiting + "/approve").session(reader).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());

        // Deactivating the account ends the open session.
        Long id = jdbc.queryForObject("select id from app_user where username = 'reader'", Long.class);
        users.update(id, "Reader", false, Set.of("VIEWER"), null, null);
        mvc.perform(get("/api/org/snapshot").session(reader)).andExpect(status().isUnauthorized());
    }

    @Test
    void repeatedWrongPasswordsLockTheAccount() throws Exception {
        users.create("locked", "Locked", "right-pass-12", Set.of("VIEWER"));
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"locked\",\"password\":\"wrong\"}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"locked\",\"password\":\"right-pass-12\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void administratorSeesUsersAndAudit() throws Exception {
        MockHttpSession admin = signIn("admin", "Test-Admin-Pass-1");
        mvc.perform(get("/api/users").session(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/audit").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].action").exists());
    }

    @Test
    void auditRecordsCannotBeChanged() {
        assertThat(jdbc.queryForObject("select count(*) from audit_log", Integer.class)).isPositive();
        assertThatThrownBy(() -> jdbc.update("update audit_log set summary = 'x'")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from audit_log")).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("truncate audit_log")).hasMessageContaining("append-only");
    }
}
