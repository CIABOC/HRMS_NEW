package lk.gov.ciaboc.hrms;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.cadre.*;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.masterdata.*;
import lk.gov.ciaboc.hrms.organization.*;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.SsoPerson;
import lk.gov.ciaboc.hrms.security.UserService;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.assertj.core.api.AbstractThrowableAssert;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs against a real PostgreSQL, because the rules rely on its exclusion constraints, triggers and locks. */
@SpringBootTest(properties = {"hrms.jobs.enabled=false", "hrms.sso.client-id=" + FakeSso.CLIENT_ID, "hrms.sso.client-secret=" + FakeSso.CLIENT_SECRET})
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    protected static final LocalDate JAN = LocalDate.of(2026, 1, 1);
    protected static final LocalDate MAR = LocalDate.of(2026, 3, 1);
    protected static final LocalDate JUN = LocalDate.of(2026, 6, 1);
    protected static final LocalDate SEP = LocalDate.of(2026, 9, 1);

    private static final EmbeddedPostgres POSTGRES;
    protected static final FakeSso SSO = new FakeSso();
    private static final AtomicInteger COUNTER = new AtomicInteger();

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        r.add("spring.datasource.username", () -> "postgres");
        r.add("hrms.sso.url", SSO::url);
    }

    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected CadreService cadre;
    @Autowired protected CadreReportService reports;
    @Autowired protected CadreLedger ledger;
    @Autowired protected ChangeSetService changes;
    @Autowired protected StructureRecords records;
    @Autowired protected EstablishmentService establishment;
    @Autowired protected DesignationRepository designations;
    @Autowired protected lk.gov.ciaboc.hrms.person.PersonService people;
    @Autowired protected EmployeeRepository employees;
    @Autowired protected PostOccupancyRepository occupancies;
    @Autowired protected lk.gov.ciaboc.hrms.recruitment.SchemeService schemes;

    /** A designation of its own, so that tests do not disturb each other. */
    protected Long designation;
    protected Long grade;

    @BeforeEach
    void setUp() {
        officer();
        designation = newDesignation();
        grade = jdbc.queryForObject("select id from grade where code = 'NG'", Long.class);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    /** An establishment officer responsible for the whole Commission. */
    protected void officer() {
        as("officer", Permission.ORG_VIEW, Permission.ORG_EDIT, Permission.CADRE_EDIT, Permission.ESTABLISHMENT_EDIT, Permission.PERSON_VIEW,
                Permission.PERSON_EDIT, Permission.MASTER_EDIT, Permission.EXPORT);
    }

    protected void as(String name, Permission... permissions) {
        var auth = new TestingAuthenticationToken(name, null, java.util.Arrays.stream(permissions).map(Enum::name).toArray(String[]::new));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    /** A user who holds the permissions only within one unit and the units below it. */
    protected void asIn(String name, Long unitId, Permission... permissions) {
        String[] authorities = java.util.Arrays.stream(permissions).flatMap(p -> java.util.stream.Stream.of(p.name(), p.inUnit(unitId)))
                .toArray(String[]::new);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(name, null, authorities));
    }

    // ---- people signing in through the SSO --------------------------------------------------------------------------------

    @Autowired private UserService accounts;
    @Autowired private MockMvc browser;

    /** The person as the SSO describes them; the subject is "sub-" + username. */
    protected static SsoPerson ssoPerson(String username, String roleCode, String email, Permission... permissions) {
        return new SsoPerson("sub-" + username, username, "User " + username, email, roleCode, roleCode == null ? null : "Role " + roleCode,
                java.util.Arrays.stream(permissions).map(Permission::code).toList());
    }

    /** Records a sign-in through the SSO, without the browser steps. */
    protected AppUser person(String username, String roleCode, Permission... permissions) {
        return accounts.signedIn(ssoPerson(username, roleCode, null, permissions));
    }

    /** The claims of the ID token the SSO gives for this person. */
    protected static Map<String, Object> claims(String username, String roleCode, Permission... permissions) {
        Map<String, Object> c = new HashMap<>();
        c.put("sub", "sub-" + username);
        c.put("preferred_username", username);
        c.put("name", "User " + username);
        c.put("roles", roleCode == null ? List.of() : List.of(roleCode));
        if (roleCode != null) c.put("role_name", "Role " + roleCode);
        c.put("permissions", java.util.Arrays.stream(permissions).map(Permission::code).toList());
        c.put("sid", "sid-" + java.util.UUID.randomUUID());
        return c;
    }

    /** Signs in through the SSO as a browser does, and returns the HRMS session. */
    protected MockHttpSession signIn(String username, String roleCode, Permission... permissions) throws Exception {
        MvcResult back = signInWith(claims(username, roleCode, permissions));
        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/");
        return (MockHttpSession) back.getRequest().getSession(false);
    }

    /** Starts the sign-in, lets the SSO "sign in" a person with these claims, and returns the HRMS's answer to the way back. */
    protected MvcResult signInWith(Map<String, Object> claims) throws Exception {
        SecurityContextHolder.clearContext();
        MvcResult start = browser.perform(get("/api/oauth2/authorization/sso")).andExpect(status().is3xxRedirection()).andReturn();
        MockHttpSession session = (MockHttpSession) start.getRequest().getSession(false);
        var query = UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl()).build().getQueryParams();
        java.util.function.Function<String, String> param = n -> URLDecoder.decode(query.getFirst(n), StandardCharsets.UTF_8);
        Map<String, Object> all = new HashMap<>(claims);
        all.put("nonce", param.apply("nonce"));
        String code = SSO.issue(all, param.apply("code_challenge"), param.apply("redirect_uri"));
        return browser.perform(get("/api/login/oauth2/code/sso").param("code", code).param("state", param.apply("state")).session(session))
                .andExpect(status().is3xxRedirection()).andReturn();
    }


    protected Long newDesignation() {
        Designation d = new Designation();
        d.setCode("T" + COUNTER.incrementAndGet());
        d.setNameEn("Test designation " + d.getCode());
        return designations.save(d).getId();
    }

    /** An approved scheme of recruitment for the designation, recorded and approved by two other people. The caller stays signed in. */
    protected Long approvedScheme(Long designationId) {
        var before = SecurityContextHolder.getContext().getAuthentication();
        as("sor-recorder", Permission.RECRUITMENT_MANAGE);
        Long id = schemes.create(new lk.gov.ciaboc.hrms.recruitment.SchemeService.Input("Scheme of recruitment " + designationId, designationId, null,
                "CIABOC/SOR/" + designationId, "The Commission", JAN, "Open competitive examination followed by an interview.")).id();
        schemes.attach(id, "scheme.pdf", "%PDF-1.4 scheme of recruitment".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        schemes.submit(id);
        as("sor-approver", Permission.RECRUITMENT_APPROVE);
        schemes.approve(id, null);
        SecurityContextHolder.getContext().setAuthentication(before);
        return id;
    }

    protected Long newEmployee() {
        Employee e = new Employee();
        e.setEmployeeNo("E" + COUNTER.incrementAndGet());
        e.setFullName("Employee " + e.getEmployeeNo());
        e.setNameWithInitials(e.getFullName());
        e.setPersonId(people.newPerson(e.getFullName(), e.getNameWithInitials()).getId());
        return employees.save(e).getId();
    }

    protected Long unit(String code) {
        return jdbc.queryForObject("select id from org_unit where code = ?", Long.class, code);
    }

    protected Long category(String code) {
        return jdbc.queryForObject("select id from position_category where code = ?", Long.class, code);
    }

    protected CadreLedger.Line line(String unit) {
        return new CadreLedger.Line(designation, grade, unit(unit));
    }

    protected CadreService.Input input(String unit, int count, LocalDate from, PostStatus action, String exception) {
        return new CadreService.Input(designation, grade, unit(unit), count, from, "Commission", "REF/1", "test", action, exception);
    }

    protected Long submitCadre(CadreService.Input in) {
        officer();
        Long id = cadre.create(in).id();
        cadre.attach(id, "decision.pdf", "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII));
        cadre.submit(id);
        return id;
    }

    protected void approveCadre(String unit, int count, LocalDate from) {
        approveCadre(input(unit, count, from, PostStatus.FROZEN, null));
    }

    protected void approveCadre(CadreService.Input in) {
        Long id = submitCadre(in);
        as("approver", Permission.CADRE_APPROVE, Permission.CADRE_EXCEPTION_APPROVE);
        cadre.approve(id, null);
        officer();
    }

    protected List<Long> activePosts(String unit) {
        return ledger.activePosts(line(unit)).stream().map(PostVersion::getPostId).toList();
    }

    protected PostOccupancy postTo(Long postId, Long employeeId, MovementType type, LocalDate from) {
        return postTo(postId, employeeId, type, from, null, null);
    }

    protected PostOccupancy postTo(Long postId, Long employeeId, MovementType type, LocalDate from, LocalDate lastDay, String exception) {
        return establishment.record(postId, new EstablishmentService.Movement(employeeId, type, from, lastDay, "Commission", null, null, exception));
    }

    protected CadreReportService.Row figures(String unit, LocalDate date) {
        return reports.report(date, CadreReportService.GroupBy.LINE).stream()
                .filter(r -> designation.equals(r.designationId()) && unit(unit).equals(r.unitId())).findFirst().orElse(null);
    }

    protected Long draft(LocalDate date) {
        officer();
        return changes.create(new ChangeSetService.Details("Test", date, "test", null)).id();
    }

    protected ChangeSetDto add(Long draft, ChangeType type, Long target, Long to) {
        return changes.addItems(draft, List.of(new ChangeSetService.ItemInput(type, target, to, null)));
    }

    protected Long addUnit(Long draft, String type, Long parent) {
        String code = "TU" + COUNTER.incrementAndGet();
        Long typeId = jdbc.queryForObject("select id from org_unit_type where code = ?", Long.class, type);
        changes.addItems(draft, List.of(new ChangeSetService.ItemInput(ChangeType.CREATE_UNIT, null, null,
                new UnitData(code, "Unit " + code, null, null, typeId, parent, null, null))));
        return unit(code);
    }

    protected void approve(Long draft) {
        changes.submit(draft);
        as("approver", Permission.ORG_APPROVE);
        changes.approve(draft, null);
        officer();
    }

    protected static AbstractThrowableAssert<?, ?> refused(ThrowingCallable call) {
        return assertThatThrownBy(call).isInstanceOf(BusinessException.class);
    }
}
