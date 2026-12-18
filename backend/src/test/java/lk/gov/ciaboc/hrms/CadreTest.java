package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import lk.gov.ciaboc.hrms.cadre.CadreReportService;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.security.Permission;
import org.junit.jupiter.api.Test;

class CadreTest extends IntegrationTest {

    @Test
    void increaseCreatesVacantPostsFromTheEffectiveDateAndKeepsHistory() {
        approveCadre("IT", 3, MAR);
        approveCadre("IT", 5, JUN);

        assertThat(figures("IT", MAR.minusDays(1))).isNull();
        assertThat(figures("IT", JUN.minusDays(1))).extracting(CadreReportService.Row::approved, CadreReportService.Row::vacant).containsExactly(3, 3);
        assertThat(figures("IT", JUN)).extracting(CadreReportService.Row::approved, CadreReportService.Row::vacant).containsExactly(5, 5);
        assertThat(activePosts("IT")).hasSize(5);
        assertThat(reports.history(designation, null)).extracting(CadreReportService.HistoryRow::previous, CadreReportService.HistoryRow::approved)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(3, 5), org.assertj.core.groups.Tuple.tuple(0, 3));
    }

    @Test
    void aSecondChangeOnTheSameDayKeepsTheFirstInHistory() {
        approveCadre("IT", 3, MAR);
        approveCadre("IT", 4, MAR);
        assertThat(figures("IT", MAR).approved()).isEqualTo(4);
        assertThat(reports.history(designation, null)).extracting(CadreReportService.HistoryRow::replacedSameDay).containsExactly(false, true);
    }

    @Test
    void reductionFreezesOnlyVacantPosts() {
        approveCadre("IT", 10, JAN);
        List<Long> posts = activePosts("IT");
        for (int i = 2; i < 10; i++) postTo(posts.get(i), newEmployee(), MovementType.APPOINTMENT, MAR);

        approveCadre("IT", 8, JUN); // the example in requirement 6.5

        assertThat(figures("IT", JUN)).extracting(CadreReportService.Row::approved, CadreReportService.Row::filled, CadreReportService.Row::vacant,
                CadreReportService.Row::frozen).containsExactly(8, 8, 0, 2);
        assertThat(activePosts("IT")).containsExactlyElementsOf(posts.subList(2, 10));
        assertThat(figures("IT", JUN.minusDays(1)).approved()).isEqualTo(10);
    }

    @Test
    void aLaterIncreaseReinstatesFrozenPostsBeforeCreatingNewOnes() {
        approveCadre("IT", 3, JAN);
        List<Long> original = activePosts("IT");
        approveCadre("IT", 1, MAR);
        approveCadre("IT", 4, JUN);
        assertThat(activePosts("IT")).hasSize(4).containsAll(original);
    }

    @Test
    void reductionBelowFilledPostsNeedsAnExceptionWithAReason() {
        approveCadre("IT", 2, JAN);
        for (Long p : activePosts("IT")) postTo(p, newEmployee(), MovementType.APPOINTMENT, MAR);

        officer();
        Long id = cadre.create(input("IT", 1, JUN, PostStatus.ABOLISHED, null)).id();
        cadre.attach(id, "d.pdf", "%PDF-1".getBytes(StandardCharsets.US_ASCII));
        refused(() -> cadre.submit(id)).hasMessageContaining("below the filled posts (2 are filled)");

        cadre.update(id, input("IT", 1, JUN, PostStatus.ABOLISHED, "Commission decision 12"));
        cadre.submit(id);
        as("approver", Permission.CADRE_APPROVE);
        refused(() -> cadre.approve(id, null)).hasMessageContaining("do not have permission");
        as("approver", Permission.CADRE_APPROVE, Permission.CADRE_EXCEPTION_APPROVE);
        cadre.approve(id, null);

        assertThat(figures("IT", JUN)).extracting(CadreReportService.Row::approved, CadreReportService.Row::filled, CadreReportService.Row::excess)
                .containsExactly(1, 2, 1);

        // When one of the two leaves, the surplus post is frozen instead of becoming a vacancy.
        PostOccupancy leaving = occupancies.findInForce(JUN).stream().filter(o -> activePosts("IT").contains(o.getPostId())).findFirst().orElseThrow();
        officer();
        establishment.end(leaving.getId(), LocalDate.of(2026, 8, 31), EndReason.RETIREMENT, null);
        assertThat(figures("IT", SEP)).extracting(CadreReportService.Row::filled, CadreReportService.Row::vacant, CadreReportService.Row::excess,
                CadreReportService.Row::frozen).containsExactly(1, 0, 0, 1);
    }

    @Test
    void requestsNeedADocumentAndASecondPerson() {
        officer();
        Long id = cadre.create(input("IT", 1, JAN, PostStatus.FROZEN, null)).id();
        refused(() -> cadre.submit(id)).hasMessageContaining("Attach the circular");
        refused(() -> cadre.attach(id, "evil.pdf", "<html>".getBytes(StandardCharsets.US_ASCII))).hasMessageContaining("Only PDF");
        cadre.attach(id, "d.pdf", "%PDF-1".getBytes(StandardCharsets.US_ASCII));
        cadre.submit(id);
        refused(() -> cadre.approve(id, null)).hasMessageContaining("someone else must decide");
        as("approver", Permission.CADRE_APPROVE);
        refused(() -> cadre.refuse(id, RequestStatus.RETURNED, " ")).hasMessageContaining("remarks");
        cadre.refuse(id, RequestStatus.RETURNED, "Wrong reference");
        officer();
        assertThat(cadre.submit(id).status()).isEqualTo(RequestStatus.SUBMITTED);
    }

    @Test
    void changesCannotBeSlippedInBeforeAScheduledOne() {
        approveCadre("IT", 2, SEP);
        officer();
        refused(() -> cadre.create(input("IT", 3, JUN, PostStatus.FROZEN, null))).hasMessageContaining("takes effect on 2026/09/01");
    }

    @Test
    void aRequestWrittenAgainstAnOldNumberIsNotApplied() {
        Long stale = submitCadre(input("IT", 2, JAN, PostStatus.FROZEN, null));
        approveCadre("IT", 5, JAN);
        as("approver", Permission.CADRE_APPROVE);
        refused(() -> cadre.approve(stale, null)).hasMessageContaining("has changed to 5");
    }

    @Test
    void reportRollsUnitsUpToTheirDivision() {
        Long draft = draft(JAN);
        Long section = addUnit(draft, "UNIT", unit("LEG"));
        approve(draft);
        String code = jdbc.queryForObject("select code from org_unit where id = ?", String.class, section);
        int before = reports.report(JAN, CadreReportService.GroupBy.DIVISION).stream().filter(r -> unit("LEG").equals(r.unitId()))
                .mapToInt(CadreReportService.Row::approved).sum();
        approveCadre(code, 2, JAN);
        approveCadre("LEG", 1, JAN);
        int after = reports.report(JAN, CadreReportService.GroupBy.DIVISION).stream().filter(r -> unit("LEG").equals(r.unitId()))
                .mapToInt(CadreReportService.Row::approved).sum();
        assertThat(after - before).isEqualTo(3);
    }
}
