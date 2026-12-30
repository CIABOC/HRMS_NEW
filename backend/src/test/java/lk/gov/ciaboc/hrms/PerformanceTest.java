package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.performance.*;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

class PerformanceTest extends IntegrationTest {

    private static final AtomicInteger N = new AtomicInteger();

    @Autowired PerformanceSetupService setup;
    @Autowired AppraisalService appraisals;
    @Autowired CareerService career;
    @Autowired UserService userService;
    @Autowired MockMvc mvc;

    private String user(Long employeeId) {
        String name = "perf" + N.incrementAndGet() + "_" + System.nanoTime() % 100000;
        AppUser u = userService.create(name, "User " + name, "Perf-Test-Pass-1", Set.of("EMPLOYEE"));
        if (employeeId != null) jdbc.update("update app_user set employee_id = ? where id = ?", employeeId, u.getId());
        return u.getUsername();
    }

    private void hr() {
        as("hr", Permission.PERFORMANCE_MANAGE, Permission.PERFORMANCE_CONFIGURE);
    }

    private Period period() {
        hr();
        Long policy = setup.policyOn(setup.today()).getId();
        return setup.savePeriod(null, new PerformanceSetupService.PeriodInput("P" + N.incrementAndGet() + System.nanoTime() % 10000, "Test period",
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), policy));
    }

    private Long legalOfficerSet() {
        return jdbc.queryForObject("select id from perf_kpi_set where name = 'Legal Officer (UMDPMM example)'", Long.class);
    }

    @Test
    void anAppraisalGoesFromPlanningToAnIncrementDecision() {
        Period p = period();
        Long employee = newEmployee();
        String emp = user(employee);
        String sup = user(null);
        String rev = user(null);
        String outsider = user(null);

        hr();
        Long id = appraisals.create(new AppraisalService.CreateInput(p.getId(), employee, sup, rev, legalOfficerSet())).getId();
        refused(() -> appraisals.create(new AppraisalService.CreateInput(p.getId(), employee, sup, rev, null))).hasMessageContaining("already has");

        // Both sides agree the goals; the employee cannot supervise.
        as(emp);
        appraisals.agree(id);
        refused(() -> appraisals.evaluate(id, new AppraisalService.EvalInput(List.of(), List.of(), null)));
        as(sup);
        Appraisal a = appraisals.agree(id);
        assertThat(a.getStatus()).isEqualTo(Appraisal.Status.IN_PROGRESS);
        List<Line> lines = a.getLines();
        List<Rating> ratings = a.getRatings();
        assertThat(lines).hasSize(6);

        // Self-evaluation.
        as(emp);
        appraisals.saveSelf(id, new AppraisalService.SelfInput(lines.stream().map(l -> new AppraisalService.SelfLine(l.getId(), l.getTarget(), null)).toList(),
                ratings.stream().map(r -> new AppraisalService.SelfRating(r.getId(), 90d)).toList(), "Done"));
        assertThat(appraisals.submitSelf(id).getStatus()).isEqualTo(Appraisal.Status.SUPERVISOR_REVIEW);

        // A preview shows what figures being typed would give, with the same calculation, and stores nothing.
        as(sup);
        Scoring.Result preview = appraisals.preview(id, new AppraisalService.PreviewInput(true,
                lines.stream().map(l -> new AppraisalService.PreviewLine(l.getId(), l.getTarget() * 0.9, false)).toList(),
                ratings.stream().map(r -> new AppraisalService.PreviewRating(r.getId(), 80d)).toList()));
        assertThat(preview.gepi()).isCloseTo(88, within(1e-9));
        assertThat(jdbc.queryForObject("select count(*) from perf_line where appraisal_id = ? and actual is not null", Integer.class, id)).isZero();
        refused(() -> appraisals.preview(id, new AppraisalService.PreviewInput(true,
                List.of(new AppraisalService.PreviewLine(lines.getFirst().getId(), -1d, false)), List.of()))).hasMessageContaining("negative");
        as(outsider);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> appraisals.preview(id, new AppraisalService.PreviewInput(false, List.of(), List.of())))
                .isInstanceOf(lk.gov.ciaboc.hrms.common.OutOfScopeException.class);

        // The supervisor verifies at 90% of every target, rates 80, and proposes a demerit the employee answers.
        as(sup);
        appraisals.evaluate(id, new AppraisalService.EvalInput(lines.stream().map(l -> new AppraisalService.EvalLine(l.getId(), l.getTarget() * 0.9, null, null)).toList(),
                ratings.stream().map(r -> new AppraisalService.EvalRating(r.getId(), 80d, null)).toList(), "Verified"));
        Long demerit = appraisals.proposeDemerit(id, new AppraisalService.DemeritInput(LocalDate.of(2025, 6, 1), "Late file return", "MODERATE"))
                .getDemerits().getFirst().getId();
        refused(() -> appraisals.proposeDemerit(id, new AppraisalService.DemeritInput(LocalDate.of(2024, 6, 1), "Outside", "MINOR")))
                .hasMessageContaining("must fall within");
        as(emp);
        appraisals.respondToDemerit(id, demerit, "The file was returned the next morning.");
        as(sup);
        assertThat(appraisals.submitForReview(id).getStatus()).isEqualTo(Appraisal.Status.REVIEW);

        // The reviewer must decide the demerit before approving. 90 x 80% + 80 x 15% + 80 x 5% = 88, less 1.
        as(rev);
        refused(() -> appraisals.approve(id, null)).hasMessageContaining("demerit");
        appraisals.decideDemerit(id, demerit, true, "Established by the file register.");
        a = appraisals.approve(id, "Agreed");
        assertThat(a.getNepi()).isCloseTo(87, within(1e-9));
        assertThat(a.getCategory()).isEqualTo("Very Good");

        as(emp);
        assertThat(appraisals.acknowledge(id, null).getStatus()).isEqualTo(Appraisal.Status.FINAL);

        // HR prepares the increment; someone else decides it.
        as("hr", Permission.PERFORMANCE_MANAGE, Permission.PERFORMANCE_DECIDE);
        Increment i = career.prepare(id, new CareerService.PrepareInput(85_000d, 2_400d, true, true));
        assertThat(i.isPerformanceOk()).isTrue();
        refused(() -> career.decide(id, new CareerService.DecideInput(Increment.Decision.APPROVED, null, null))).hasMessageContaining("someone else");
        as("authority", Permission.PERFORMANCE_DECIDE, Permission.PERFORMANCE_MANAGE);
        refused(() -> career.decide(id, new CareerService.DecideInput(Increment.Decision.WITHHELD, null, null))).hasMessageContaining("reason");
        career.decide(id, new CareerService.DecideInput(Increment.Decision.APPROVED, null, "AA/2025/1"));
        CareerService.IncrementRow row = career.increments(p.getId()).stream().filter(r -> r.appraisalId().equals(id)).findFirst().orElseThrow();
        assertThat(row.newBasic()).isEqualTo(87_400);
        assertThat(row.eligible()).isTrue();

        // The Career Performance Index uses the final appraisal.
        assertThat(career.career(employee).cpi().cpi()).isCloseTo(87, within(1e-9));
    }

    @Test
    void anAppealCanSendTheAppraisalBackToTheSupervisor() {
        Period p = period();
        Long employee = newEmployee();
        String emp = user(employee);
        String sup = user(null);
        String rev = user(null);
        hr();
        Long id = appraisals.create(new AppraisalService.CreateInput(p.getId(), employee, sup, rev, null)).getId();
        // Goals with weights that do not total 100 cannot be agreed.
        appraisals.plan(id, new AppraisalService.PlanInput(List.of(new AppraisalService.LineInput(null, null, null, "Files closed",
                Scoring.Measure.NUMBER, Scoring.Direction.HIGHER, "files", 10d, 60d, null)), List.of()));
        as(emp);
        refused(() -> appraisals.agree(id)).hasMessageContaining("total 100");
        hr();
        Long line = appraisals.plan(id, new AppraisalService.PlanInput(List.of(new AppraisalService.LineInput(null, null, null, "Files closed",
                Scoring.Measure.NUMBER, Scoring.Direction.HIGHER, "files", 10d, 100d, null)), List.of())).getLines().getFirst().getId();
        as(emp);
        appraisals.agree(id);
        as(sup);
        appraisals.agree(id);
        as(emp);
        appraisals.saveSelf(id, new AppraisalService.SelfInput(List.of(new AppraisalService.SelfLine(line, 10d, null)), List.of(), null));
        appraisals.submitSelf(id);
        as(sup);
        appraisals.evaluate(id, new AppraisalService.EvalInput(List.of(new AppraisalService.EvalLine(line, 5d, null, null)), List.of(), null));
        appraisals.submitForReview(id);
        as(rev);
        assertThat(appraisals.approve(id, null).getNepi()).isCloseTo(50, within(1e-9));
        as(emp);
        appraisals.appeal(id, "Five files were transferred to another officer.");

        // The people involved cannot decide their own appeal; an authority can.
        as(sup, Permission.PERFORMANCE_DECIDE);
        refused(() -> appraisals.decideAppeal(id, Appraisal.AppealOutcome.REVISED, "x"));
        as("authority", Permission.PERFORMANCE_DECIDE);
        Appraisal a = appraisals.decideAppeal(id, Appraisal.AppealOutcome.REVISED, "Exclude the transferred files.");
        assertThat(a.getStatus()).isEqualTo(Appraisal.Status.SUPERVISOR_REVIEW);
        assertThat(a.getNepi()).isNull();
    }

    @Test
    void theEmployeeSeesTheirAppraisalThroughTheApi() throws Exception {
        Period p = period();
        Long employee = newEmployee();
        String emp = user(employee);
        String sup = user(null);
        String rev = user(null);
        String other = user(null);
        hr();
        Long id = appraisals.create(new AppraisalService.CreateInput(p.getId(), employee, sup, rev, legalOfficerSet())).getId();
        SecurityContextHolder.clearContext();

        MockHttpSession session = signIn(emp);
        mvc.perform(get("/api/performance/appraisals/" + id).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(6))
                .andExpect(jsonPath("$.parts[0]").value("EMPLOYEE"))
                .andExpect(jsonPath("$.actions").value(org.hamcrest.Matchers.hasItem("agree")))
                .andExpect(jsonPath("$.policy.workWeight").value(80));
        mvc.perform(get("/api/performance/appraisals").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].actionNeeded").value(true));
        mvc.perform(post("/api/performance/appraisals/" + id + "/agree").session(session).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeAgreed").value(true));
        // Setup is readable by everyone signed in, but only officers change it.
        mvc.perform(get("/api/performance/kpis").session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/performance/kpis").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());

        // Someone with no part in it cannot see it.
        mvc.perform(get("/api/performance/appraisals/" + id).session(signIn(other))).andExpect(status().isForbidden());
    }

    private MockHttpSession signIn(String username) throws Exception {
        SecurityContextHolder.clearContext();
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"Perf-Test-Pass-1\"}".formatted(username)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
}
