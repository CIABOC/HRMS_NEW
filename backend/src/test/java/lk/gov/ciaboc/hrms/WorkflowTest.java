package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import lk.gov.ciaboc.hrms.cadre.CadreService;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.security.UserService;
import lk.gov.ciaboc.hrms.workflow.WorkflowConfigService;
import lk.gov.ciaboc.hrms.workflow.WorkflowConfigService.StepInput;
import lk.gov.ciaboc.hrms.workflow.WorkflowService;
import lk.gov.ciaboc.hrms.workflow.WorkflowStep.ApproverType;
import lk.gov.ciaboc.hrms.workflow.WorkflowStep.UnitRule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Cadre requests going through configured, multi-stage approval. */
class WorkflowTest extends IntegrationTest {

    private static final AtomicInteger N = new AtomicInteger();

    @Autowired WorkflowConfigService config;
    @Autowired WorkflowService engine;
    @Autowired UserService userService;
    @Autowired Clock clock;

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private String user(String prefix, String role) {
        String name = prefix + N.incrementAndGet() + "_" + System.nanoTime() % 100000;
        person(name, role, role.equals("APPROVING_AUTHORITY") ? new Permission[] {Permission.ORG_VIEW, Permission.CADRE_APPROVE}
                : new Permission[] {Permission.ORG_VIEW, Permission.EXPORT});
        return name;
    }

    private void publishCadreWorkflow(List<StepInput> steps) {
        as("wfadmin", Permission.WORKFLOW_ADMIN);
        Long draft = config.draft(CadreService.PROCESS);
        config.saveSteps(draft, steps);
        config.publish(draft, today(), "test");
        officer();
    }

    private static StepInput divisionApproval() {
        return new StepInput(1, "Approving authority", ApproverType.PERMISSION, "CADRE_APPROVE", UnitRule.SUBJECT_UNIT, null, null, null);
    }

    /** Puts the single-step cadre approval back, since all tests share one database. */
    @AfterEach
    void restore() {
        publishCadreWorkflow(List.of(divisionApproval()));
    }

    @Test
    void stagesRunInOrderAndTheChangeIsMadeOnlyAtTheEnd() {
        String dg = user("dg", "VIEWER");
        publishCadreWorkflow(List.of(divisionApproval(),
                new StepInput(2, "Director General", ApproverType.USER, dg, UnitRule.ANY, null, null, null),
                new StepInput(3, "Commission decision for large increases", ApproverType.USER, dg, UnitRule.ANY, "change", ">=", "5")));

        Long id = submitCadre(input("FIN", 2, SEP, PostStatus.FROZEN, null));
        as("approver", Permission.ORG_VIEW, Permission.CADRE_APPROVE);
        assertThat(engine.inbox()).extracting(WorkflowService.InboxItem::subjectId).contains(id);
        cadre.approve(id, "Recommended");
        assertThat(cadre.get(id).status()).isEqualTo(RequestStatus.SUBMITTED);
        assertThat(activePosts("FIN")).isEmpty();
        // The division approver cannot also decide the Director General's stage.
        assertThatThrownBy(() -> cadre.approve(id, null)).isInstanceOf(OutOfScopeException.class);

        WorkflowService.Status status = engine.status(CadreService.PROCESS, id);
        assertThat(status.rounds().getFirst().stages()).extracting(WorkflowService.StageView::state).containsExactly("DONE", "CURRENT", "SKIPPED");
        assertThat(jdbc.queryForObject("select count(*) from notification where username = ?", Integer.class, dg)).isEqualTo(1);

        as(dg, Permission.ORG_VIEW);
        assertThat(engine.status(CadreService.PROCESS, id).canAct()).isTrue();
        cadre.approve(id, null);
        assertThat(cadre.get(id).status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(activePosts("FIN")).hasSize(2);
        assertThat(engine.status(CadreService.PROCESS, id).rounds().getFirst().tasks()).extracting(WorkflowService.TaskView::decidedBy)
                .containsExactly("approver", dg);
    }

    @Test
    void aReturnedRequestStartsAgainFromTheFirstStage() {
        String dg = user("dg", "VIEWER");
        publishCadreWorkflow(List.of(divisionApproval(), new StepInput(2, "Director General", ApproverType.USER, dg, UnitRule.ANY, null, null, null)));

        Long id = submitCadre(input("FIN", 1, SEP, PostStatus.FROZEN, null));
        as("approver", Permission.ORG_VIEW, Permission.CADRE_APPROVE);
        cadre.approve(id, null);
        as(dg, Permission.ORG_VIEW);
        refused(() -> cadre.refuse(id, RequestStatus.RETURNED, " ")).hasMessageContaining("remarks");
        cadre.refuse(id, RequestStatus.RETURNED, "Attach the Commission decision, not the draft");
        assertThat(cadre.get(id).status()).isEqualTo(RequestStatus.RETURNED);

        officer();
        cadre.submit(id);
        WorkflowService.Status status = engine.status(CadreService.PROCESS, id);
        assertThat(status.rounds()).hasSize(2);
        assertThat(status.rounds().getFirst().currentStage()).isEqualTo(1);
        assertThat(status.rounds().get(1).status()).hasToString("RETURNED");
    }

    @Test
    void aDelegateApprovesOnBehalfOfTheApprover() {
        publishCadreWorkflow(List.of(divisionApproval()));
        String head = user("head", "APPROVING_AUTHORITY");
        String deputy = user("deputy", "VIEWER");
        as(head, Permission.ORG_VIEW);
        config.delegate(new WorkflowConfigService.DelegationInput(null, deputy, CadreService.PROCESS, today(), today().plusDays(10), "Annual leave"));

        Long id = submitCadre(input("FIN", 1, SEP, PostStatus.FROZEN, null));
        as(deputy, Permission.ORG_VIEW);
        WorkflowService.Status status = engine.status(CadreService.PROCESS, id);
        assertThat(status.canAct()).isTrue();
        assertThat(status.actingFor()).isEqualTo(head);
        cadre.approve(id, null);
        assertThat(cadre.get(id).status()).isEqualTo(RequestStatus.APPROVED);
        assertThat(engine.status(CadreService.PROCESS, id).rounds().getFirst().tasks().getFirst().actingFor()).isEqualTo(head);

        // Ended delegations no longer count.
        as(head, Permission.ORG_VIEW);
        Long delegation = config.delegations().stream().filter(d -> d.delegate().equals(deputy)).findFirst().orElseThrow().id();
        config.revoke(delegation);
        Long next = submitCadre(input("FIN", 2, SEP, PostStatus.FROZEN, null));
        as(deputy, Permission.ORG_VIEW);
        assertThat(engine.status(CadreService.PROCESS, next).canAct()).isFalse();
    }

    @Test
    void aTaskCanBeForwardedToANamedPerson() {
        publishCadreWorkflow(List.of(divisionApproval()));
        String expert = user("expert", "VIEWER");
        Long id = submitCadre(input("FIN", 1, SEP, PostStatus.FROZEN, null));
        as("approver", Permission.ORG_VIEW, Permission.CADRE_APPROVE);
        Long task = engine.status(CadreService.PROCESS, id).taskId();
        refused(() -> engine.forward(task, expert, "")).hasMessageContaining("why");
        engine.forward(task, expert, "Please examine the financial impact");
        // Only the named person can decide it now.
        assertThatThrownBy(() -> cadre.approve(id, null)).isInstanceOf(OutOfScopeException.class);
        as(expert, Permission.ORG_VIEW);
        cadre.approve(id, null);
        assertThat(cadre.get(id).status()).isEqualTo(RequestStatus.APPROVED);
    }

    @Test
    void aRoleFromTheSsoApprovesWithinTheUnitsItsHolderIsLimitedTo() {
        as("wfadmin", Permission.WORKFLOW_ADMIN);
        Long draft = config.draft(CadreService.PROCESS);
        StepInput byRole = new StepInput(1, "Head of finance", ApproverType.ROLE, "FINANCE_HEAD", UnitRule.SUBJECT_UNIT, null, null, null);
        refused(() -> config.saveSteps(draft, List.of(byRole))).hasMessageContaining("signed in with");

        String head = user("finhead", "VIEWER");
        person(head, "FINANCE_HEAD", Permission.ORG_VIEW);
        as("wfadmin", Permission.WORKFLOW_ADMIN);
        config.saveSteps(draft, List.of(byRole));
        config.publish(draft, today(), "test");

        Long id = submitCadre(input("FIN", 1, SEP, PostStatus.FROZEN, null));
        as(head, Permission.ORG_VIEW);
        assertThat(engine.status(CadreService.PROCESS, id).canAct()).isTrue();

        // Limited to another division, the head no longer approves for finance.
        as("useradmin", Permission.USER_ADMIN);
        Long headId = jdbc.queryForObject("select id from app_user where username = ?", Long.class, head);
        userService.addLimit(headId, unit("IT"), today(), null, "Appointed head of the IT division");
        as(head, Permission.ORG_VIEW);
        assertThat(engine.status(CadreService.PROCESS, id).canAct()).isFalse();
    }

    @Test
    void invalidConfigurationIsRefusedAndPublishedVersionsAreFixed() {
        as("wfadmin", Permission.WORKFLOW_ADMIN);
        Long draft = config.draft(CadreService.PROCESS);
        refused(() -> config.saveSteps(draft, List.of(new StepInput(1, "X", ApproverType.PERMISSION, "NO_SUCH_PERMISSION", UnitRule.ANY, null, null, null))))
                .hasMessageContaining("valid permission");
        refused(() -> config.saveSteps(draft, List.of(new StepInput(1, "X", ApproverType.PERMISSION, "CADRE_APPROVE", UnitRule.ANY, "salary", ">", "1"))))
                .hasMessageContaining("not a fact");
        refused(() -> config.publish(draft, today().minusDays(1), null)).hasMessageContaining("past");
        config.saveSteps(draft, List.of(divisionApproval()));
        config.publish(draft, today(), null);
        refused(() -> config.saveSteps(draft, List.of(divisionApproval()))).hasMessageContaining("published");
    }
}
