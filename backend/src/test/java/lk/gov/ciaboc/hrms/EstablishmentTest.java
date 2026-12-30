package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import lk.gov.ciaboc.hrms.cadre.CadreReportService;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.security.Permission;
import org.junit.jupiter.api.Test;

class EstablishmentTest extends IntegrationTest {

    @Test
    void aPostHasOneHolderAndAnEmployeeOnePermanentPost() {
        approveCadre("FIN", 2, JAN);
        List<Long> posts = activePosts("FIN");
        Long a = newEmployee();
        postTo(posts.get(0), a, MovementType.APPOINTMENT, MAR);
        refused(() -> postTo(posts.get(0), newEmployee(), MovementType.APPOINTMENT, JUN)).hasMessageContaining("already held by");
        refused(() -> postTo(posts.get(1), a, MovementType.APPOINTMENT, JUN)).hasMessageContaining("Record a transfer or promotion instead");
        refused(() -> postTo(posts.get(1), newEmployee(), MovementType.APPOINTMENT, JAN.minusDays(1))).hasMessageContaining("cannot start before");
    }

    @Test
    void transferEndsTheOldPostingTheDayBefore() {
        approveCadre("FIN", 1, JAN);
        approveCadre("ADM", 1, JAN);
        Long a = newEmployee();
        postTo(activePosts("FIN").getFirst(), a, MovementType.APPOINTMENT, MAR);
        postTo(activePosts("ADM").getFirst(), a, MovementType.TRANSFER, JUN);

        assertThat(figures("FIN", JUN.minusDays(1)).filled()).isEqualTo(1);
        assertThat(figures("FIN", JUN)).extracting(CadreReportService.Row::filled, CadreReportService.Row::vacant).containsExactly(0, 1);
        assertThat(figures("ADM", JUN).filled()).isEqualTo(1);
        assertThat(occupancies.findByEmployeeIdOrderByEffectiveFromDescIdDesc(a)).extracting(PostOccupancy::lastDay, PostOccupancy::getEndReason)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(null, null),
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 5, 31), EndReason.TRANSFER));
    }

    @Test
    void actingCoverLeavesThePostVacant() {
        approveCadre("FIN", 1, JAN);
        Long p = activePosts("FIN").getFirst();
        PostOccupancy acting = postTo(p, newEmployee(), MovementType.ACTING, MAR, LocalDate.of(2026, 5, 31), null);
        assertThat(figures("FIN", MAR)).extracting(CadreReportService.Row::filled, CadreReportService.Row::vacant, CadreReportService.Row::acting)
                .containsExactly(0, 1, 1);
        assertThat(figures("FIN", JUN).acting()).isZero();
        // Cover blocks removing the post, rather than silently stranding the acting officer.
        officer();
        refused(() -> cadre.create(input("FIN", 0, MAR, PostStatus.FROZEN, null))).hasMessageContaining("End that cover");
        establishment.end(acting.getId(), MAR, EndReason.END_OF_COVER, null);
        approveCadre("FIN", 0, JUN);
    }

    @Test
    void fillingAPostThatIsNoLongerApprovedNeedsAnException() {
        approveCadre("FIN", 1, JAN);
        Long p = activePosts("FIN").getFirst();
        approveCadre("FIN", 0, MAR);
        Long a = newEmployee();
        refused(() -> postTo(p, a, MovementType.APPOINTMENT, JUN, null, "reason")).hasMessageContaining("exception permission");
        as("senior", Permission.ESTABLISHMENT_EDIT, Permission.ESTABLISHMENT_EXCEPTION);
        refused(() -> postTo(p, a, MovementType.APPOINTMENT, JUN)).hasMessageContaining("Enter the reason");
        postTo(p, a, MovementType.APPOINTMENT, JUN, null, "Court order");
        assertThat(figures("FIN", JUN)).extracting(CadreReportService.Row::approved, CadreReportService.Row::filled, CadreReportService.Row::excess)
                .containsExactly(0, 1, 1);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'APPOINTMENT_EXCEPTION' and reason = 'Court order'", Integer.class))
                .isEqualTo(1);
    }
}
