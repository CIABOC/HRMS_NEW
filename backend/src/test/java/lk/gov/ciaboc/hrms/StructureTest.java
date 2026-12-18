package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import lk.gov.ciaboc.hrms.cadre.CadreReportService;
import lk.gov.ciaboc.hrms.establishment.MovementType;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.organization.ChangeType;
import org.junit.jupiter.api.Test;

class StructureTest extends IntegrationTest {

    @Test
    void theElevenDivisionsAreSeededInTheProposedStructure() {
        var units = records.on(JAN).getUnits();
        java.util.function.Function<String, Long> parentOf = code -> units.get(unit(code)).getData().parentId();
        assertThat(parentOf.apply("DG")).isEqualTo(unit("CIABOC"));
        assertThat(parentOf.apply("ADDLDG")).isEqualTo(unit("DG"));
        assertThat(parentOf.apply("LAW")).isEqualTo(unit("ADDLDG"));
        java.util.Map.of("INV", "DG", "CMP", "DG", "IAD", "DG", "LEG", "LAW", "CRT", "LAW", "PRV", "PRVAL", "ALD", "PRVAL",
                        "ADM", "CORP", "FIN", "CORP", "PPT", "CORP")
                .forEach((division, leader) -> assertThat(parentOf.apply(division)).as(division).isEqualTo(unit(leader)));
        assertThat(parentOf.apply("IT")).isEqualTo(unit("CORP"));
    }

    @Test
    void aDropChangesNothingOfficialUntilApproved() {
        approveCadre("INV", 2, JAN);
        Long p = activePosts("INV").getFirst();
        Long draft = draft(JUN);
        add(draft, ChangeType.MOVE_POST, p, unit("CMP"));
        assertThat(records.on(JUN).getPosts().get(p).getUnitId()).isEqualTo(unit("INV"));
        approve(draft);

        assertThat(records.on(JUN.minusDays(1)).getPosts().get(p).getUnitId()).isEqualTo(unit("INV"));
        assertThat(records.on(JUN).getPosts().get(p).getUnitId()).isEqualTo(unit("CMP"));
        // The approved number moves with the post.
        assertThat(figures("INV", JUN).approved()).isEqualTo(1);
        assertThat(figures("CMP", JUN)).extracting(CadreReportService.Row::approved, CadreReportService.Row::vacant).containsExactly(1, 1);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'MOVE_POST' and entity_id = ? and username = 'approver'", Integer.class, p))
                .isEqualTo(1);
    }

    @Test
    void droppingSomethingBackWhereItWasRemovesTheChange() {
        Long draft = draft(JUN);
        add(draft, ChangeType.CATEGORIZE_DESIGNATION, designation, category("LEGAL"));
        assertThat(add(draft, ChangeType.CATEGORIZE_DESIGNATION, designation, category("EXEC")).items()).hasSize(1);
        assertThat(add(draft, ChangeType.CATEGORIZE_DESIGNATION, designation, null).items()).isEmpty();
    }

    @Test
    void circularAndMisplacedUnitsAreRefusedWithAReason() {
        Long setup = draft(JAN);
        Long a = addUnit(setup, "UNIT", unit("IT"));
        Long b = addUnit(setup, "UNIT", a);
        approve(setup);
        Long draft = draft(JUN);
        refused(() -> add(draft, ChangeType.MOVE_UNIT, a, b)).hasMessageContaining("circular hierarchy");
        refused(() -> add(draft, ChangeType.MOVE_UNIT, unit("IT"), unit("FIN"))).hasMessageContaining("cannot be placed under the Division");
        refused(() -> add(draft, ChangeType.MOVE_UNIT, unit("CIABOC"), unit("FIN"))).hasMessageContaining("top of the structure");
        assertThat(changes.get(draft).items()).isEmpty();
        assertThat(add(draft, ChangeType.MOVE_UNIT, b, unit("FIN")).issues()).isEmpty();
    }

    @Test
    void aCircleThatWouldOnlyCloseLaterIsRefusedToo() {
        Long setup = draft(JAN);
        Long a = addUnit(setup, "UNIT", unit("IT"));
        Long b = addUnit(setup, "UNIT", unit("IT"));
        approve(setup);
        Long later = draft(SEP);
        add(later, ChangeType.MOVE_UNIT, a, b);
        approve(later);
        // On 1 June a is not yet under b, so putting b under a looks harmless until September.
        Long draft = draft(JUN);
        refused(() -> add(draft, ChangeType.MOVE_UNIT, b, a)).hasMessageContaining("circular").hasMessageContaining("2026/09/01");
    }

    @Test
    void circularReportingIsRefused() {
        approveCadre("LEG", 3, JAN);
        List<Long> p = activePosts("LEG");
        Long draft = draft(MAR);
        add(draft, ChangeType.SET_REPORTING, p.get(1), p.get(0));
        add(draft, ChangeType.SET_REPORTING, p.get(2), p.get(1));
        refused(() -> add(draft, ChangeType.SET_REPORTING, p.get(0), p.get(2))).hasMessageContaining("circular reporting line");
        refused(() -> add(draft, ChangeType.SET_REPORTING, p.get(0), p.get(0))).hasMessageContaining("circular");
        approve(draft);
        assertThat(records.on(MAR).supervisor(p.get(2))).isEqualTo(p.get(1));

        // A supervisor post cannot be abolished from under its subordinates.
        postTo(p.get(1), newEmployee(), MovementType.APPOINTMENT, MAR);
        postTo(p.get(2), newEmployee(), MovementType.APPOINTMENT, MAR);
        officer();
        refused(() -> cadre.create(input("LEG", 2, JUN, PostStatus.ABOLISHED, null))).hasMessageContaining("1 post reports");
    }

    @Test
    void aClosedCategoryAcceptsNothing() {
        jdbc.update("insert into position_category (code, name_en, closed, created_by) values ('OLD', 'Old', true, 't') on conflict do nothing");
        jdbc.update("insert into position_category_version (category_id, effective_from, created_by) values (?, '2026-01-01', 't')", category("OLD"));
        Long draft = draft(JUN);
        refused(() -> add(draft, ChangeType.CATEGORIZE_DESIGNATION, designation, category("OLD"))).hasMessageContaining("that category is closed");
    }

    @Test
    void aUnitWithApprovedPostsCannotCloseAndClosingAbolishesFrozenPosts() {
        Long setup = draft(JAN);
        Long u = addUnit(setup, "UNIT", unit("IT"));
        approve(setup);
        String code = jdbc.queryForObject("select code from org_unit where id = ?", String.class, u);
        approveCadre(code, 1, JAN);
        Long p = activePosts(code).getFirst();
        Long draft = draft(JUN);
        refused(() -> add(draft, ChangeType.CLOSE_UNIT, u, null)).hasMessageContaining("1 approved post");
        approveCadre(code, 0, MAR);
        add(draft, ChangeType.CLOSE_UNIT, u, null);
        approve(draft);
        assertThat(records.on(JUN).getUnits().get(u).isActive()).isFalse();
        assertThat(records.on(JUN).getPosts().get(p).getStatus()).isEqualTo(PostStatus.ABOLISHED);
        assertThat(records.on(MAR).getUnits().get(u).isActive()).isTrue();
    }

    @Test
    void aDraftOvertakenByAnotherApprovalMustBeRedone() {
        Long first = draft(JUN);
        Long second = draft(JUN);
        add(first, ChangeType.CATEGORIZE_DESIGNATION, designation, category("LEGAL"));
        add(second, ChangeType.CATEGORIZE_DESIGNATION, designation, category("EXEC"));
        approve(first);
        refused(() -> changes.submit(second)).hasMessageContaining("changed officially after this draft");
    }

    @Test
    void unitsProposedInADraftCanBeUsedAndRemovedWithinIt() {
        approveCadre("IT", 1, JAN);
        Long draft = draft(JUN);
        Long u = addUnit(draft, "DEPARTMENT", unit("IT"));
        Long move = add(draft, ChangeType.MOVE_POST, activePosts("IT").getFirst(), u).items().getLast().id();
        Long creation = changes.get(draft).items().getFirst().id();
        refused(() -> changes.removeItem(draft, creation)).hasMessageContaining("Undo those first");
        changes.removeItem(draft, move);
        changes.removeItem(draft, creation);
        assertThat(jdbc.queryForObject("select count(*) from org_unit where id = ?", Integer.class, u)).isZero();
    }
}
