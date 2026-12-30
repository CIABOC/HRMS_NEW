package lk.gov.ciaboc.hrms.demo;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.cadre.CadreChangeRequestRepository;
import lk.gov.ciaboc.hrms.cadre.CadreService;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.masterdata.*;
import lk.gov.ciaboc.hrms.organization.*;
import lk.gov.ciaboc.hrms.security.UserService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import lk.gov.ciaboc.hrms.security.Permission;
import static lk.gov.ciaboc.hrms.security.Permission.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Fills an empty database with fictional people and cadre numbers, using the same services and approvals as real users.
 * The figures are invented: CIABOC's approved cadre must be entered from its own circulars.
 */
@Component
@Profile("demo")
@RequiredArgsConstructor
public class DemoDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    private final UserService users;
    private final CadreChangeRequestRepository requests;
    private final CadreService cadre;
    private final ChangeSetService changes;
    private final EstablishmentService establishment;
    private final DesignationRepository designations;
    private final lk.gov.ciaboc.hrms.person.PersonService people;
    private final GradeRepository grades;
    private final OrgUnitRepository units;
    private final OrgUnitTypeRepository unitTypes;
    private final PositionCategoryRepository categories;
    private final EmployeeRepository employees;
    private final PostVersionRepository postVersions;
    private final PostRepository posts;
    private final PostOccupancyRepository occupancies;
    private final Clock clock;
    private final lk.gov.ciaboc.hrms.security.AppUserRepository appUsers;


    private int employeeNo;

    @EventListener(ApplicationReadyEvent.class)
    @Order(10)
    public void seed() {
        // The designations are reference data from a migration, so only past work means the database is not empty.
        if (requests.count() > 0) return;
        try {
            log.info("Seeding fictional demo data ...");
            // The demo people sign in through the SSO under these usernames, and are linked to these records then.
            person("officer", "Demo Establishment Officer", "ESTABLISHMENT_OFFICER", "Establishment Officer", ORG_VIEW, ORG_EDIT, CADRE_EDIT,
                    ESTABLISHMENT_EDIT, PERSON_VIEW, PERSON_EDIT, MASTER_EDIT, EXPORT);
            person("senior", "Demo Senior Establishment Officer", "SENIOR_ESTABLISHMENT_OFFICER", "Senior Establishment Officer", ORG_VIEW,
                    ORG_EDIT, CADRE_EDIT, ESTABLISHMENT_EDIT, ESTABLISHMENT_EXCEPTION, PERSON_VIEW, PERSON_EDIT, PERSON_RESTRICTED, MASTER_EDIT,
                    EXPORT, PERFORMANCE_CONFIGURE, PERFORMANCE_MANAGE, RECRUITMENT_MANAGE, VACANCY_CONFIGURE);
            person("approver", "Demo Approving Authority", "APPROVING_AUTHORITY", "Approving Authority", ORG_VIEW, ORG_APPROVE, CADRE_APPROVE,
                    CADRE_EXCEPTION_APPROVE, PERSON_VIEW, PERSON_RESTRICTED, EXPORT, PERFORMANCE_DECIDE, PERFORMANCE_MANAGE, RECRUITMENT_APPROVE);
            person("auditor", "Demo Auditor", "AUDITOR", "Auditor", ORG_VIEW, PERSON_VIEW, PERSON_RESTRICTED, AUDIT_VIEW, EXPORT);
            person("viewer", "Demo Report Viewer", "VIEWER", "Viewer", ORG_VIEW, EXPORT);
            as("officer");
            referenceData();
            structureAndCategories();
            cadreAndPeople();
            openWork();
            log.info("Demo data ready. People: officer, senior, approver, auditor, viewer; give them accounts with these usernames in the SSO.");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void referenceData() {
        ref(new Grade(), grades, "SP", "Special Grade", 1);
        ref(new Grade(), grades, "G1", "Grade I", 2);
        ref(new Grade(), grades, "G2", "Grade II", 3);
        ref(new Grade(), grades, "G3", "Grade III", 4);
        String[][] list = {{"DIR", "Director"}, {"DD", "Deputy Director"}, {"AD", "Assistant Director"}, {"LO", "Legal Officer"},
                {"IO", "Investigation Officer"}, {"ICT", "ICT Officer"}, {"ACC", "Accountant"}, {"MA", "Management Assistant"},
                {"OA", "Office Assistant"}, {"DRV", "Driver"}};
        for (int i = 0; i < list.length; i++) {
            String code = list[i][0];
            if (designations.findAll().stream().noneMatch(d -> d.getCode().equals(code))) ref(new Designation(), designations, code, list[i][1], 100 + i);
        }
    }

    private <T extends RefEntity> void ref(T e, org.springframework.data.jpa.repository.JpaRepository<T, Long> repo, String code, String name, int order) {
        e.setCode(code);
        e.setNameEn(name);
        e.setSortOrder(order);
        repo.save(e);
    }

    private void structureAndCategories() {
        Long unitType = unitTypes.findAll().stream().filter(t -> t.getCode().equals("UNIT")).findFirst().orElseThrow().getId();
        List<ChangeSetService.ItemInput> items = new ArrayList<>();
        items.add(newUnit("IT-DEV", "Systems Development Unit", unitType, "IT"));
        items.add(newUnit("IT-NET", "Network and Infrastructure Unit", unitType, "IT"));
        items.add(newUnit("ADM-EST", "Establishment Unit", unitType, "ADM"));
        Map.of("DIR", "EXEC", "DD", "EXEC", "AD", "EXEC", "LO", "LEGAL", "IO", "INVEST", "MA", "MA", "OA", "SUPPORT")
                .forEach((d, c) -> items.add(new ChangeSetService.ItemInput(ChangeType.CATEGORIZE_DESIGNATION, designation(d), category(c), null)));
        approve(changes.create(new ChangeSetService.Details("Demo: units and position categories", START, "Demo data", "DEMO/ORG/1")), items);
    }

    private ChangeSetService.ItemInput newUnit(String code, String name, Long type, String parent) {
        return new ChangeSetService.ItemInput(ChangeType.CREATE_UNIT, null, null,
                new UnitData(code, name, null, null, type, unit(parent), null, null));
    }

    private void approve(ChangeSetDto set, List<ChangeSetService.ItemInput> items) {
        changes.addItems(set.id(), items);
        changes.submit(set.id());
        as("approver");
        changes.approve(set.id(), null);
        as("officer");
    }

    private void cadreAndPeople() {
        for (String u : List.of("INV", "CRT", "PPT", "IT", "IAD", "ALD", "ADM", "PRV", "FIN", "CMP", "LEG")) {
            cadre("DIR", "SP", u, 1, 1);
            cadre("AD", "G1", u, 2, u.equals("PRV") || u.equals("IAD") ? 1 : 2);
            cadre("MA", "G2", u, 3, u.length() % 2 == 0 ? 3 : 2);
            cadre("OA", "G3", u, 1, 1);
        }
        cadre("DD", "G1", "INV", 2, 1);
        cadre("IO", "G2", "INV", 12, 9);
        cadre("IO", "G2", "CMP", 4, 4);
        cadre("LO", "G1", "LEG", 8, 6);
        cadre("LO", "G1", "CRT", 5, 5);
        cadre("ICT", "G2", "IT-DEV", 4, 3);
        cadre("ICT", "G2", "IT-NET", 3, 2);
        cadre("ACC", "G1", "FIN", 3, 2);
        cadre("DRV", "G3", "ADM", 6, 5);

        // An acting appointment, a transfer and a known retirement date.
        Long actingPost = postsOf("AD", "PRV").getLast();
        Long covering = holder("OA", "PRV");
        record(actingPost, covering, MovementType.ACTING, LocalDate.of(2026, 9, 1), LocalDate.of(2027, 2, 28));
        record(postsOf("MA", "INV").getLast(), holder("MA", "PRV"), MovementType.TRANSFER, LocalDate.of(2026, 8, 1), null);
        reportingLines();
    }

    private void reportingLines() {
        List<ChangeSetService.ItemInput> items = new ArrayList<>();
        for (String u : List.of("INV", "IT", "LEG", "ADM")) {
            Long director = postsOf("DIR", u).getFirst();
            postsOf("AD", u).forEach(p -> items.add(new ChangeSetService.ItemInput(ChangeType.SET_REPORTING, p, director, null)));
            Long assistant = postsOf("AD", u).getFirst();
            postsOf("MA", u).forEach(p -> items.add(new ChangeSetService.ItemInput(ChangeType.SET_REPORTING, p, assistant, null)));
        }
        approve(changes.create(new ChangeSetService.Details("Demo: reporting lines", LocalDate.of(2026, 8, 1), "Demo data", null)), items);
    }

    /** Leaves one request of each kind waiting for the approver. */
    private void openWork() {
        LocalDate today = LocalDate.now(clock);
        cadre.submit(request("ICT", "G2", "IT-DEV", 6, today.plusMonths(1).withDayOfMonth(1), "Demo: two more developers"));
        ChangeSetDto set = changes.create(new ChangeSetService.Details("Demo: strengthen complaint handling", today, "Balance the workload", "DEMO/ORG/3"));
        changes.addItems(set.id(), List.of(
                new ChangeSetService.ItemInput(ChangeType.MOVE_POST, postsOf("IO", "INV").getLast(), unit("CMP"), null),
                new ChangeSetService.ItemInput(ChangeType.CATEGORIZE_DESIGNATION, designation("DRV"), category("SUPPORT"), null)));
        changes.submit(set.id());
    }

    private void cadre(String designation, String grade, String unit, int approved, int filled) {
        Long id = request(designation, grade, unit, approved, START, "Demo data");
        cadre.submit(id);
        as("approver");
        cadre.approve(id, null);
        as("officer");
        List<Long> created = postsOf(designation, unit);
        for (int i = 0; i < filled; i++) {
            Employee e = new Employee();
            e.setEmployeeNo("DEMO-%03d".formatted(++employeeNo));
            e.setFullName("Demo Employee %03d".formatted(employeeNo));
            e.setNameWithInitials("Demo Employee %03d".formatted(employeeNo));
            e.setPersonId(people.newPerson(e.getFullName(), e.getNameWithInitials()).getId());
            employees.save(e);
            record(created.get(i), e.getId(), MovementType.APPOINTMENT, LocalDate.of(2026, 1, 15),
                    employeeNo % 23 == 0 ? LocalDate.of(2027, 1, 31) : null);
        }
    }

    private Long request(String designation, String grade, String unit, int count, LocalDate from, String reason) {
        Long id = cadre.create(new CadreService.Input(designation(designation), grade(grade), unit(unit), count, from, "Demo Commission decision",
                "DEMO/CADRE/" + unit + "/" + designation, reason, PostStatus.FROZEN, null)).id();
        cadre.attach(id, "demo-decision.pdf", "%PDF-1.4\n% Demo document\n%%EOF".getBytes(StandardCharsets.US_ASCII));
        return id;
    }

    private void record(Long postId, Long employeeId, MovementType type, LocalDate from, LocalDate lastDay) {
        establishment.record(postId, new EstablishmentService.Movement(employeeId, type, from, lastDay, "Demo authority", null, null, null));
    }

    private Long holder(String designation, String unit) {
        Map<Long, Long> byPost = employees.findAll().stream().flatMap(e -> occupancy(e.getId()).stream().map(p -> Map.entry(p, e.getId())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
        return postsOf(designation, unit).stream().map(byPost::get).filter(Objects::nonNull).findFirst().orElseThrow();
    }

    private List<Long> occupancy(Long employeeId) {
        return occupancies.findPermanentReaching(employeeId, START.plusMonths(1)).stream().map(PostOccupancy::getPostId).toList();
    }

    private List<Long> postsOf(String designation, String unit) {
        Long d = designation(designation);
        Long u = unit(unit);
        Set<Long> ofDesignation = posts.findAll().stream().filter(p -> p.getDesignationId().equals(d)).map(Post::getId).collect(Collectors.toSet());
        return postVersions.findAll().stream().filter(v -> v.getEffectiveTo() == null && v.getUnitId().equals(u) && ofDesignation.contains(v.getPostId()))
                .map(PostVersion::getPostId).sorted().toList();
    }

    private Long designation(String code) {
        return designations.findAll().stream().filter(d -> d.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    private Long grade(String code) {
        return grades.findAll().stream().filter(d -> d.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    private Long unit(String code) {
        return units.findAll().stream().filter(d -> d.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    private Long category(String code) {
        return categories.findAll().stream().filter(d -> d.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    /** Acts as the demo user with that user's real permissions, as if signed in. */
    private void person(String username, String name, String roleCode, String roleName, Permission... permissions) {
        if (appUsers.findByUsernameIgnoreCase(username).isEmpty()) users.createUnlinked(username, name, roleCode, roleName, Set.of(permissions));
    }

    private void as(String username) {
        SecurityContextHolder.getContext().setAuthentication(appUsers.findByUsernameIgnoreCase(username)
                .map(u -> (org.springframework.security.core.Authentication) lk.gov.ciaboc.hrms.security.UserService.authentication(u, LocalDate.now(clock)))
                .orElseGet(() -> UsernamePasswordAuthenticationToken.authenticated(username, null, AuthorityUtils.NO_AUTHORITIES)));
    }
}
