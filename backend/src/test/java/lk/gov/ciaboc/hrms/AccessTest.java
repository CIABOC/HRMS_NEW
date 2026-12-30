package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.establishment.MovementType;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.person.FileData;
import lk.gov.ciaboc.hrms.person.PersonFileVersion.Source;
import lk.gov.ciaboc.hrms.person.PersonService;
import lk.gov.ciaboc.hrms.person.PersonService.Kind;
import lk.gov.ciaboc.hrms.person.PersonService.Opening;
import lk.gov.ciaboc.hrms.security.Permission;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/** Officers limited to a unit see and change only the records of that unit; personal file documents are never lost. */
class AccessTest extends IntegrationTest {

    private static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);

    private static FileData sheet(Map<String, List<Map<String, String>>> tables) {
        String nic = "%012d".formatted(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
        return new FileData(Map.of("title", "Mr.", "last_name", "SILVA", "initials", "K.", "names_by_initials", "Kamal",
                "gender", "Male", "date_of_birth", "1985-03-04", "nic_no", nic), tables);
    }

    /** Opens an employee's personal file and posts the employee to a new post in the unit. Returns the person. */
    private Long staffIn(String unit, Map<String, List<Map<String, String>>> tables) {
        officer();
        Long person = people.open(new Opening(Kind.EMPLOYEE, "AT" + ThreadLocalRandom.current().nextInt(1_000_000), null, sheet(tables), Source.MANUAL, null));
        Long employee = employees.findByPersonId(person).orElseThrow().getId();
        approveCadre(unit, 1, JAN);
        postTo(activePosts(unit).getFirst(), employee, MovementType.APPOINTMENT, JAN);
        return person;
    }

    private Long documentType(String code) {
        return jdbc.queryForObject("select id from document_type where code = ?", Long.class, code);
    }

    @Test
    void aDivisionOfficerSeesOnlyTheFilesOfTheirDivision() {
        Long fin = staffIn("FIN", Map.of("dependants", List.of(Map.of("dep_name", "Saman Silva", "dep_relationship", "Son"))));
        Long son = people.get(fin).relations().getFirst().personId();
        designation = newDesignation();
        Long inv = staffIn("INV", null);
        officer();
        Long candidate = people.open(new Opening(Kind.CANDIDATE, null, "Investigator", sheet(null), Source.MANUAL, null));

        asIn("finance-hr", unit("FIN"), Permission.PERSON_VIEW);
        assertThat(people.get(fin).person().id()).isEqualTo(fin);
        assertThat(people.list()).extracting(PersonService.Summary::id).contains(fin, son).doesNotContain(inv, candidate);
        assertThatThrownBy(() -> people.get(inv)).isInstanceOf(OutOfScopeException.class);
        assertThatThrownBy(() -> people.documents(inv)).isInstanceOf(OutOfScopeException.class);
        assertThatThrownBy(() -> people.history(candidate)).isInstanceOf(OutOfScopeException.class);

        // Opening a file for someone not yet posted is for officers responsible for the whole Commission.
        asIn("finance-hr", unit("FIN"), Permission.PERSON_VIEW, Permission.PERSON_EDIT);
        assertThatThrownBy(() -> people.open(new Opening(Kind.CANDIDATE, null, null, sheet(null), Source.MANUAL, null)))
                .isInstanceOf(OutOfScopeException.class);
    }

    @Test
    void restrictedDocumentsAreWithheldFromOfficersWithoutThePermission() {
        Long person = staffIn("FIN", null);
        Long disciplinary = documentType("25");
        assertThatThrownBy(() -> people.file(person, new PersonService.DocumentInput(disciplinary, JUN, "DIS/1", "Warning"), "order.pdf", PDF))
                .isInstanceOf(OutOfScopeException.class);

        as("senior", Permission.PERSON_VIEW, Permission.PERSON_EDIT, Permission.PERSON_RESTRICTED);
        Long doc = people.file(person, new PersonService.DocumentInput(disciplinary, JUN, "DIS/1", "Warning"), "order.pdf", PDF);
        Long page = people.documents(person).getFirst().files().getFirst().id();
        assertThat(people.page(person, doc, page)).isNotNull();

        officer();
        PersonService.DocumentDto seen = people.documents(person).getFirst();
        assertThat(seen.withheld()).isTrue();
        assertThat(seen.referenceNo()).isNull();
        assertThat(seen.remarks()).isNull();
        assertThat(seen.files()).isEmpty();
        assertThatThrownBy(() -> people.page(person, doc, page)).isInstanceOf(OutOfScopeException.class);
    }

    @Test
    void documentsAreVoidedNotDeleted() {
        Long person = staffIn("FIN", null);
        Long doc = people.file(person, new PersonService.DocumentInput(documentType("15"), JUN, null, null), "degree.pdf", PDF);
        refused(() -> people.voidDocument(person, doc, " ")).hasMessageContaining("reason");
        people.voidDocument(person, doc, "Filed in the wrong personal file");
        refused(() -> people.voidDocument(person, doc, "again")).hasMessageContaining("voided already");
        refused(() -> people.addPage(person, doc, "page2.pdf", PDF)).hasMessageContaining("voided");

        PersonService.DocumentDto d = people.documents(person).getFirst();
        assertThat(d.voidedBy()).isEqualTo("officer");
        assertThat(d.voidReason()).isEqualTo("Filed in the wrong personal file");
        assertThat(d.files()).hasSize(1);

        // Not even the application's own database user can delete them.
        assertThatThrownBy(() -> jdbc.update("delete from person_document where id = ?", doc)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from attachment where owner_type = 'PERSON_DOCUMENT' and owner_id = ?", doc))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void postingsAndCadreChangesStayWithinTheOfficersUnits() {
        approveCadre("FIN", 1, JAN);
        Long post = activePosts("FIN").getFirst();
        Long employee = newEmployee();

        asIn("investigations-hr", unit("INV"), Permission.ESTABLISHMENT_EDIT);
        assertThatThrownBy(() -> postTo(post, employee, MovementType.APPOINTMENT, MAR)).isInstanceOf(OutOfScopeException.class);
        asIn("finance-hr", unit("FIN"), Permission.ESTABLISHMENT_EDIT);
        postTo(post, employee, MovementType.APPOINTMENT, MAR);

        asIn("investigations-hr", unit("INV"), Permission.CADRE_EDIT);
        assertThatThrownBy(() -> cadre.create(input("FIN", 3, SEP, PostStatus.FROZEN, null))).isInstanceOf(OutOfScopeException.class);

        Long request = submitCadre(input("FIN", 2, SEP, PostStatus.FROZEN, null));
        asIn("investigations-head", unit("INV"), Permission.CADRE_APPROVE);
        assertThatThrownBy(() -> cadre.approve(request, null)).isInstanceOf(OutOfScopeException.class);
        asIn("finance-head", unit("FIN"), Permission.CADRE_APPROVE);
        cadre.approve(request, null);
    }
}
