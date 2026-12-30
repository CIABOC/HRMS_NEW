package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.cadre.CadreLedger;
import lk.gov.ciaboc.hrms.cadre.CadreService;
import lk.gov.ciaboc.hrms.establishment.EndReason;
import lk.gov.ciaboc.hrms.establishment.MovementType;
import lk.gov.ciaboc.hrms.establishment.PostOccupancy;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.establishment.PostVersion;
import lk.gov.ciaboc.hrms.recruitment.RecruitmentService;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.UserService;
import lk.gov.ciaboc.hrms.vacancy.AlertDelivery;
import lk.gov.ciaboc.hrms.vacancy.AlertRecipient;
import lk.gov.ciaboc.hrms.vacancy.Vacancy;
import lk.gov.ciaboc.hrms.vacancy.VacancyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class VacancyTest extends IntegrationTest {

    private static final AtomicInteger N = new AtomicInteger();

    @Autowired VacancyService vacancies;
    @Autowired RecruitmentService recruitment;
    @Autowired UserService userService;
    @Autowired Clock clock;

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** A fresh designation with this many new posts in the IT Division. */
    private List<Long> newPosts(Long designationId, int count) {
        approveCadre(new CadreService.Input(designationId, grade, unit("IT"), count, JAN, "Commission", "REF/V", "test", PostStatus.FROZEN, null));
        return ledger.activePosts(new CadreLedger.Line(designationId, grade, unit("IT"))).stream().map(PostVersion::getPostId).toList();
    }

    /** The live (or else latest) vacancy of a post. */
    private VacancyService.VacancyDto vacancyOf(Long postId) {
        as("viewer", Permission.RECRUITMENT_MANAGE);
        return vacancies.list().stream().filter(v -> v.postId().equals(postId)).findFirst().orElse(null);
    }

    private String recipient() {
        as("admin", Permission.USER_ADMIN);
        String name = "vac" + N.incrementAndGet() + "_" + System.nanoTime() % 100000;
        userService.signedIn(ssoPerson(name, "RECRUITMENT_OFFICER", name + "@ciaboc.gov.lk", Permission.ORG_VIEW, Permission.RECRUITMENT_MANAGE));
        return name;
    }

    @Test
    void aRetirementIsForeseenAlertedOnceAndTheVacancyClosesWhenFilled() {
        String hr = recipient();
        Long d = newDesignation();
        Long post = newPosts(d, 1).getFirst();
        Long holder = newEmployee();
        LocalDate sixtieth = today().plusDays(45);
        jdbc.update("update person set date_of_birth = ? where id = (select person_id from employee where id = ?)", sixtieth.minusYears(60), holder);
        officer();
        PostOccupancy posting = postTo(post, holder, MovementType.APPOINTMENT, JAN);

        // 5.1, 5.2: the retirement date is worked out from the date of birth and the 60-day lead time is reached.
        vacancies.sync();
        VacancyService.VacancyDto v = vacancyOf(post);
        assertThat(v.status()).isEqualTo(Vacancy.Status.FORECAST);
        assertThat(v.cause()).isEqualTo(Vacancy.Cause.RETIREMENT);
        assertThat(v.projected()).isTrue();
        assertThat(v.expectedDate()).isEqualTo(sixtieth);
        assertThat(v.sorNo()).isNull();
        VacancyService.Detail detail = vacancies.get(v.id());
        assertThat(detail.alerts()).hasSize(1);
        assertThat(detail.alerts().getFirst().leadDays()).isEqualTo(60);
        assertThat(detail.alerts().getFirst().title()).contains("is expected to become vacant").contains("in 45 days");

        // 5.3: in the application and by email to the configured recipients; no mail server here, which is recorded.
        List<VacancyService.DeliveryDto> mine = detail.alerts().getFirst().deliveries().stream().filter(x -> x.username().equals(hr)).toList();
        assertThat(mine).extracting(VacancyService.DeliveryDto::channel).containsExactlyInAnyOrder(AlertDelivery.Channel.IN_APP, AlertDelivery.Channel.EMAIL);
        assertThat(mine).filteredOn(x -> x.channel() == AlertDelivery.Channel.IN_APP).extracting(VacancyService.DeliveryDto::status)
                .containsExactly(AlertDelivery.Status.SENT);
        assertThat(mine).filteredOn(x -> x.channel() == AlertDelivery.Channel.EMAIL).extracting(VacancyService.DeliveryDto::status)
                .containsExactly(AlertDelivery.Status.NOT_CONFIGURED);
        assertThat(jdbc.queryForObject("select count(*) from notification where username = ? and link = ?", Integer.class, hr, "/vacancies/" + v.id()))
                .isEqualTo(1);

        // Running again sends nothing new.
        vacancies.sync();
        assertThat(vacancies.get(v.id()).alerts()).hasSize(1);

        // The retirement is recorded 20 days ahead: the date changes, so the 30-day lead time is alerted afresh.
        officer();
        establishment.end(posting.getId(), today().plusDays(19), EndReason.RETIREMENT, "Retires");
        vacancies.sync();
        v = vacancyOf(post);
        assertThat(v.projected()).isFalse();
        assertThat(v.expectedDate()).isEqualTo(today().plusDays(20));
        assertThat(vacancies.get(v.id()).alerts()).extracting(VacancyService.AlertDto::leadDays).containsExactly(30, 60);

        // 5.7: appointing a successor fills the vacancy and stops the emails still waiting.
        jdbc.update("""
                update vacancy_alert_delivery set status = 'PENDING' where channel = 'EMAIL'
                and alert_id in (select id from vacancy_alert where vacancy_id = ?)""", v.id());
        officer();
        postTo(post, newEmployee(), MovementType.APPOINTMENT, today().plusDays(20));
        vacancies.sync();
        v = vacancyOf(post);
        assertThat(v.status()).isEqualTo(Vacancy.Status.FILLED);
        assertThat(v.filledOn()).isEqualTo(today().plusDays(20));
        assertThat(vacancies.get(v.id()).alerts().stream().flatMap(a -> a.deliveries().stream())
                .filter(x -> x.channel() == AlertDelivery.Channel.EMAIL)).extracting(VacancyService.DeliveryDto::status)
                .containsOnly(AlertDelivery.Status.CANCELLED);
        vacancies.sync();
        assertThat(vacancies.get(v.id()).alerts()).hasSize(2);

        // The register is a record.
        Long id = v.id();
        assertThatThrownBy(() -> jdbc.update("delete from vacancy where id = ?", id)).hasMessageContaining("cannot be deleted");
    }

    @Test
    void aSuddenResignationAndANewPostAreRegisteredAndAnAdvertLinksTheVacancy() {
        recipient();
        Long d = newDesignation();
        List<Long> posts = newPosts(d, 2);
        Long holder = newEmployee();
        officer();
        PostOccupancy posting = postTo(posts.get(0), holder, MovementType.APPOINTMENT, JAN);
        establishment.end(posting.getId(), today().minusDays(3), EndReason.RESIGNATION, "Resigned");

        vacancies.sync();
        // Vacant for two days: an alert on the day, as it could not be foreseen.
        VacancyService.VacancyDto resigned = vacancyOf(posts.get(0));
        assertThat(resigned.status()).isEqualTo(Vacancy.Status.OPEN);
        assertThat(resigned.cause()).isEqualTo(Vacancy.Cause.RESIGNATION);
        assertThat(resigned.leavingEmployee()).contains("Employee");
        assertThat(vacancies.get(resigned.id()).alerts()).singleElement().satisfies(a -> {
            assertThat(a.leadDays()).isZero();
            assertThat(a.title()).contains("is vacant from");
        });
        // A post new since January from a cadre increase: registered, but too old for an early alert.
        VacancyService.VacancyDto created = vacancyOf(posts.get(1));
        assertThat(created.cause()).isEqualTo(Vacancy.Cause.CADRE_INCREASE);
        assertThat(created.status()).isEqualTo(Vacancy.Status.OPEN);
        assertThat(vacancies.get(created.id()).alerts()).isEmpty();

        // 5.5, 5.6: the scheme in force shows on the vacancy; publishing the advert marks it advertised and links it.
        Long sor = approvedScheme(d);
        assertThat(vacancyOf(posts.get(0)).sorId()).isEqualTo(sor);
        as("recruiter", Permission.RECRUITMENT_MANAGE);
        Long advert = recruitment.create(new RecruitmentService.Input("Test post", d, grade, posts, "Duties.", "Requirements.", null, null,
                today().plusDays(21), sor)).id();
        recruitment.submit(advert);
        as("approver", Permission.RECRUITMENT_APPROVE);
        recruitment.approve(advert, null);
        as("recruiter", Permission.RECRUITMENT_MANAGE);
        recruitment.publish(advert);
        vacancies.sync();
        assertThat(vacancyOf(posts.get(0)).status()).isEqualTo(Vacancy.Status.ADVERTISED);
        assertThat(vacancyOf(posts.get(0)).advertId()).isEqualTo(advert);
        as("recruiter", Permission.RECRUITMENT_MANAGE);
        assertThat(recruitment.get(advert).vacancies()).extracting(RecruitmentService.VacancyRef::vacancyNo)
                .containsExactlyInAnyOrder(resigned.vacancyNo(), created.vacancyNo());
    }

    @Test
    void theSettingsAreCheckedAndChangesAreAudited() {
        as("config", Permission.VACANCY_CONFIGURE);
        VacancyService.SettingsDto before = vacancies.settingsView();
        assertThat(before.leadDays()).containsExactly(90, 60, 30);
        assertThat(before.retirementAge()).isEqualTo(60);
        assertThat(before.mailServerReady()).isFalse();
        refused(() -> vacancies.updateSettings(new VacancyService.SettingsInput(List.of(), 60, 365, true))).hasMessageContaining("at least one");
        refused(() -> vacancies.updateSettings(new VacancyService.SettingsInput(List.of(400), 60, 365, true))).hasMessageContaining("0 to 365");
        refused(() -> vacancies.updateSettings(new VacancyService.SettingsInput(List.of(90), 45, 365, true))).hasMessageContaining("50 to 70");
        refused(() -> vacancies.updateSettings(new VacancyService.SettingsInput(List.of(200), 60, 100, true))).hasMessageContaining("longest lead time");

        VacancyService.SettingsDto after = vacancies.updateSettings(new VacancyService.SettingsInput(List.of(30, 120, 60), 60, 365, true));
        assertThat(after.leadDays()).containsExactly(120, 60, 30);
        refused(() -> vacancies.addRecipient(AlertRecipient.Kind.ROLE, "NO_SUCH_ROLE")).hasMessageContaining("no role");
        // Roles are defined in the SSO; the HRMS knows those of the people who have signed in.
        person("vacauth" + N.incrementAndGet(), "APPROVING_AUTHORITY", Permission.ORG_VIEW);
        as("config", Permission.VACANCY_CONFIGURE);
        VacancyService.SettingsDto withUser = vacancies.addRecipient(AlertRecipient.Kind.ROLE, "APPROVING_AUTHORITY");
        refused(() -> vacancies.addRecipient(AlertRecipient.Kind.ROLE, "approving_authority")).hasMessageContaining("Already");
        Long added = withUser.recipients().stream().filter(r -> r.value().equals("APPROVING_AUTHORITY")).findFirst().orElseThrow().id();
        vacancies.removeRecipient(added);
        vacancies.updateSettings(new VacancyService.SettingsInput(List.of(90, 60, 30), 60, 365, true));
        assertThat(jdbc.queryForObject("select count(*) from audit_log where entity_type = 'VacancySetting'", Integer.class)).isGreaterThanOrEqualTo(4);
    }
}
