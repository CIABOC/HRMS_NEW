package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.cadre.CadreLedger;
import lk.gov.ciaboc.hrms.cadre.CadreService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.establishment.MovementType;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.establishment.PostVersion;
import lk.gov.ciaboc.hrms.recruitment.SchemeService;
import lk.gov.ciaboc.hrms.recruitment.SchemeOfRecruitment;
import lk.gov.ciaboc.hrms.recruitment.ApplicationLimiter;
import lk.gov.ciaboc.hrms.recruitment.CareersService;
import lk.gov.ciaboc.hrms.recruitment.JobApplication;
import lk.gov.ciaboc.hrms.recruitment.RecruitmentService;
import lk.gov.ciaboc.hrms.recruitment.VacancyAdvert;
import lk.gov.ciaboc.hrms.security.Permission;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** Job adverts from preparation to the public careers page, and the applications and CVs that come back. */
class RecruitmentTest extends IntegrationTest {

    private static final AtomicInteger IP = new AtomicInteger();
    private static final byte[] PDF = "%PDF-1.4 curriculum vitae".getBytes(StandardCharsets.US_ASCII);

    @Autowired RecruitmentService recruitment;
    @Autowired CareersService careers;
    @Autowired MockMvc mvc;
    @Autowired Clock clock;

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private void recruiter() {
        as("recruiter", Permission.ORG_VIEW, Permission.RECRUITMENT_MANAGE, Permission.EXPORT);
    }

    /** A fresh designation with this many vacant posts in the IT Division. */
    private List<Long> vacantPosts(Long designationId, int count) {
        approveCadre(new CadreService.Input(designationId, grade, unit("IT"), count, JAN, "Commission", "REF/1", "test", PostStatus.FROZEN, null));
        return ledger.activePosts(new CadreLedger.Line(designationId, grade, unit("IT"))).stream().map(PostVersion::getPostId).toList();
    }

    private final java.util.Map<Long, Long> schemeOf = new java.util.HashMap<>();

    private RecruitmentService.Input advert(Long designationId, List<Long> posts) {
        Long sor = schemeOf.computeIfAbsent(designationId, this::approvedScheme);
        return new RecruitmentService.Input("Management Assistant", designationId, grade, posts, "Clerical and office duties.",
                "G.C.E. (A/L) in three subjects.", "Written examination and interview", "MN-3", today().plusDays(30), sor);
    }

    /** Prepares, approves and publishes an advert. */
    private RecruitmentService.AdvertDto published(Long designationId, List<Long> posts) {
        recruiter();
        Long id = recruitment.create(advert(designationId, posts)).id();
        recruitment.submit(id);
        as("approver", Permission.RECRUITMENT_APPROVE);
        recruitment.approve(id, "Approved for publication");
        recruiter();
        return recruitment.publish(id);
    }

    private MockMultipartHttpServletRequestBuilder application(String advertNo, String nic, String dob, byte[] cv) {
        String ip = "10.9.0." + IP.incrementAndGet();
        MockMultipartHttpServletRequestBuilder b = multipart("/api/public/vacancies/" + advertNo + "/applications");
        if (cv != null) b.file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", cv));
        b.param("fullName", "Kamala Perera").param("nic", nic).param("dateOfBirth", dob).param("gender", "FEMALE")
                .param("email", "kamala@example.com").param("phone", "0771234567").param("address", "12 Galle Road, Colombo 3")
                .param("qualifications", "G.C.E. (A/L) 2015: three passes").param("consent", "true");
        b.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        return b;
    }

    @Test
    void anAdvertIsApprovedPublishedAndReceivesApplications() throws Exception {
        Long d = newDesignation();
        List<Long> posts = vacantPosts(d, 2);

        recruiter();
        RecruitmentService.AdvertDto draft = recruitment.create(advert(d, posts));
        assertThat(draft.advertNo()).startsWith("VAC-");
        assertThat(draft.posts()).extracting(RecruitmentService.PostRef::coverage).containsOnly("VACANT");
        recruitment.submit(draft.id());

        // The person who prepared it cannot approve it, even with the approval permission.
        as("recruiter", Permission.RECRUITMENT_MANAGE, Permission.RECRUITMENT_APPROVE);
        assertThatThrownBy(() -> recruitment.approve(draft.id(), null)).hasMessageContaining("prepared this request yourself");
        // Not on the careers page until it is approved and published.
        assertThat(careers.open()).extracting(CareersService.PublicVacancy::advertNo).doesNotContain(draft.advertNo());

        as("approver", Permission.RECRUITMENT_APPROVE);
        assertThat(recruitment.approve(draft.id(), null).status()).isEqualTo(VacancyAdvert.Status.APPROVED);
        assertThat(careers.open()).extracting(CareersService.PublicVacancy::advertNo).doesNotContain(draft.advertNo());
        recruiter();
        assertThat(recruitment.publish(draft.id()).status()).isEqualTo(VacancyAdvert.Status.PUBLISHED);
        assertThat(careers.open()).extracting(CareersService.PublicVacancy::advertNo).contains(draft.advertNo());
        String no = draft.advertNo();

        // Applying needs no sign-in.
        SecurityContextHolder.clearContext();
        mvc.perform(get("/api/public/vacancies/" + no)).andExpect(status().isOk()).andExpect(jsonPath("$.posts").value(2));
        mvc.perform(application(no, "199512345678", "1995-04-02", PDF)).andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationNo").value(org.hamcrest.Matchers.startsWith("APP-")));
        // One application per NIC; the CV must be a PDF; the NIC must match the year of birth; the trap field must stay empty.
        mvc.perform(application(no, "199512345678", "1995-04-02", PDF)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("already been received")));
        mvc.perform(application(no, "951234567V", "1995-04-02", "not a pdf".getBytes())).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("must be a PDF")));
        mvc.perform(application(no, "951234567V", "1994-04-02", PDF)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("does not match the year of birth")));
        mvc.perform(application(no, "951234567V", "1995-04-02", PDF).param("website", "http://spam")).andExpect(status().isUnprocessableEntity());
        mvc.perform(application(no, "951234567V", "1995-04-02", null)).andExpect(status().isUnprocessableEntity());

        // Recruitment staff see the application and open the CV; opening it is audited.
        recruiter();
        List<RecruitmentService.ApplicationDto> list = recruitment.applications(draft.id());
        assertThat(list).hasSize(1);
        RecruitmentService.ApplicationDto app = list.getFirst();
        assertThat(app.nic()).isEqualTo("199512345678");
        assertThat(app.cv()).hasSize(1);
        assertThat(recruitment.cv(draft.id(), app.id(), app.cv().getFirst().id()).getBody()).isEqualTo(PDF);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_VIEW' and entity_id = ?", Long.class,
                app.cv().getFirst().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select username from audit_log where action = 'APPLY' and entity_id = ?", String.class, app.id()))
                .contains("applicant");

        // Shortlisting comes before selection, and turning someone down needs a reason.
        assertThatThrownBy(() -> recruitment.setStatus(draft.id(), app.id(), JobApplication.Status.SELECTED, null, null))
                .hasMessageContaining("Shortlist the applicant");
        assertThatThrownBy(() -> recruitment.setStatus(draft.id(), app.id(), JobApplication.Status.NOT_SHORTLISTED, " ", null))
                .hasMessageContaining("reason");
        assertThat(recruitment.setStatus(draft.id(), app.id(), JobApplication.Status.SHORTLISTED, null, app.version()).status())
                .isEqualTo(JobApplication.Status.SHORTLISTED);
        assertThatThrownBy(() -> recruitment.setStatus(draft.id(), app.id(), JobApplication.Status.SELECTED, null, app.version()))
                .hasMessageContaining("changed");

        // Applications and CVs are never deleted.
        assertThatThrownBy(() -> jdbc.update("delete from job_application where id = ?", app.id())).hasMessageContaining("cannot be deleted");
        assertThatThrownBy(() -> jdbc.update("delete from attachment where id = ?", app.cv().getFirst().id())).hasMessageContaining("cannot be deleted");

        // Closing takes it off the careers page.
        assertThat(recruitment.close(draft.id(), "Enough applications received").status()).isEqualTo(VacancyAdvert.Status.CLOSED);
        assertThatThrownBy(() -> careers.one(no)).isInstanceOf(NotFoundException.class);
        SecurityContextHolder.clearContext();
        mvc.perform(application(no, "199812345678", "1998-01-01", PDF)).andExpect(status().isNotFound());
    }

    @Test
    void onlyVacantPostsOfTheDesignationCanBeAdvertisedAndOnlyOnce() {
        Long d = newDesignation();
        List<Long> posts = vacantPosts(d, 3);
        officer();
        postTo(posts.get(0), newEmployee(), MovementType.APPOINTMENT, JAN);

        recruiter();
        Long filled = recruitment.create(advert(d, List.of(posts.get(0)))).id();
        assertThatThrownBy(() -> recruitment.submit(filled)).hasMessageContaining("not vacant");

        Long other = newDesignation();
        Long wrong = recruitment.create(advert(other, List.of(posts.get(1)))).id();
        assertThatThrownBy(() -> recruitment.submit(wrong)).hasMessageContaining("not a post of the advertised designation");

        Long first = recruitment.create(advert(d, List.of(posts.get(1), posts.get(2)))).id();
        recruitment.submit(first);
        Long second = recruitment.create(advert(d, List.of(posts.get(2)))).id();
        assertThatThrownBy(() -> recruitment.submit(second)).hasMessageContaining("already covers");

        // A submitted advert cannot be changed, and an unapproved one cannot be published.
        assertThatThrownBy(() -> recruitment.update(first, advert(d, List.of(posts.get(1))))).hasMessageContaining("can no longer be edited");
        assertThatThrownBy(() -> recruitment.publish(first)).hasMessageContaining("Only an approved advert");

        // Once the earlier advert is rejected, its posts are free again.
        as("approver", Permission.RECRUITMENT_APPROVE);
        recruitment.refuse(first, VacancyAdvert.Status.REJECTED, "Not budgeted this year");
        recruiter();
        recruitment.submit(second);
    }

    @Test
    void anAdvertNeedsAnApprovedSchemeOfRecruitment() {
        Long d = newDesignation();
        List<Long> posts = vacantPosts(d, 1);
        recruiter();
        RecruitmentService.Input in = advert(d, posts);
        Long without = recruitment.create(new RecruitmentService.Input(in.title(), d, grade, posts, in.description(), in.requirements(),
                in.selectionMethod(), in.salaryScale(), in.closingDate(), null)).id();
        assertThatThrownBy(() -> recruitment.submit(without)).hasMessageContaining("Link the approved scheme of recruitment");

        // A scheme needs its document before it can be submitted, and its preparer cannot approve it.
        Long draft = schemes.create(new SchemeService.Input("Revised scheme", d, null, "CIABOC/SOR/REV", "The Commission", JAN, "Revised method.")).id();
        assertThatThrownBy(() -> schemes.submit(draft)).hasMessageContaining("Attach the approved scheme");
        Long onDraft = recruitment.create(new RecruitmentService.Input(in.title(), d, grade, posts, in.description(), in.requirements(),
                in.selectionMethod(), in.salaryScale(), in.closingDate(), draft)).id();
        assertThatThrownBy(() -> recruitment.submit(onDraft)).hasMessageContaining("not approved");
        schemes.attach(draft, "revised.pdf", PDF);
        schemes.submit(draft);
        as("recruiter", Permission.RECRUITMENT_MANAGE, Permission.RECRUITMENT_APPROVE);
        assertThatThrownBy(() -> schemes.approve(draft, null)).hasMessageContaining("prepared this request yourself");

        // Approving the revised scheme supersedes the one in force; adverts must then follow the new one.
        as("approver", Permission.RECRUITMENT_APPROVE);
        assertThat(schemes.approve(draft, null).status()).isEqualTo(SchemeOfRecruitment.Status.APPROVED);
        assertThat(schemes.get(in.sorId()).status()).isEqualTo(SchemeOfRecruitment.Status.SUPERSEDED);
        assertThat(schemes.get(in.sorId()).supersededByNo()).isEqualTo(schemes.get(draft).sorNo());
        recruiter();
        Long old = recruitment.create(in).id();
        assertThatThrownBy(() -> recruitment.submit(old)).hasMessageContaining("superseded");
        recruitment.submit(onDraft);
        assertThatThrownBy(() -> jdbc.update("delete from scheme_of_recruitment where id = ?", draft)).hasMessageContaining("cannot be deleted");
    }

    @Test
    void staffPagesNeedThePermissionWhileTheCareersPageIsPublic() throws Exception {
        Long d = newDesignation();
        RecruitmentService.AdvertDto a = published(d, vacantPosts(d, 1));
        SecurityContextHolder.clearContext();

        mvc.perform(get("/api/public/vacancies")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(a.advertNo())));
        mvc.perform(get("/api/recruitment/adverts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recruitment/adverts/" + a.id() + "/applications")).andExpect(status().isUnauthorized());

        var clerk = new TestingAuthenticationToken("clerk", null, "ORG_VIEW", "PERSON_VIEW");
        mvc.perform(get("/api/recruitment/adverts").with(authentication(clerk))).andExpect(status().isForbidden());
        mvc.perform(get("/api/recruitment/adverts/" + a.id() + "/applications").with(authentication(clerk))).andExpect(status().isForbidden());
        mvc.perform(get("/api/recruitment/adverts/" + a.id()).with(authentication(clerk))).andExpect(status().isForbidden());

        var staff = new TestingAuthenticationToken("recruiter", null, "RECRUITMENT_MANAGE");
        mvc.perform(get("/api/recruitment/adverts/" + a.id() + "/applications").with(authentication(staff))).andExpect(status().isOk());
    }

    @Test
    void oneConnectionCannotFloodTheForm() {
        ApplicationLimiter limiter = new ApplicationLimiter(Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC));
        for (int i = 0; i < 10; i++) limiter.check("10.1.1.1");
        assertThatThrownBy(() -> limiter.check("10.1.1.1")).isInstanceOf(BusinessException.class).hasMessageContaining("Too many");
        limiter.check("10.1.1.2");
    }
}
