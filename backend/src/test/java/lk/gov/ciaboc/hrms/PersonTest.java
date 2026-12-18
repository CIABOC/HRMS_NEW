package lk.gov.ciaboc.hrms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import lk.gov.ciaboc.hrms.person.Candidate;
import lk.gov.ciaboc.hrms.person.FileData;
import lk.gov.ciaboc.hrms.person.PdsField;
import lk.gov.ciaboc.hrms.person.PersonFileVersion.Source;
import lk.gov.ciaboc.hrms.person.PersonFormService;
import lk.gov.ciaboc.hrms.person.PersonService;
import lk.gov.ciaboc.hrms.person.PersonService.Kind;
import lk.gov.ciaboc.hrms.person.PersonService.Opening;
import lk.gov.ciaboc.hrms.person.PersonService.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PersonTest extends IntegrationTest {

    @Autowired PersonFormService form;

    private static String nic() {
        return "%012d".formatted(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
    }

    private static String employeeNo() {
        return "PT" + ThreadLocalRandom.current().nextInt(1_000_000);
    }

    private static FileData sheet(String nic, Map<String, List<Map<String, String>>> tables) {
        return new FileData(Map.of("title", "mr.", "last_name", "PERERA", "initials", "A. B.", "names_by_initials", "Amal Bandara",
                "gender", "male", "date_of_birth", "1990-05-01", "nic_no", nic), tables);
    }

    @Test
    void anEmployeeFileMakesAPersonWithAVersionedDataSheet() {
        Long id = people.open(new Opening(Kind.EMPLOYEE, employeeNo(), null, sheet(nic(), null), Source.MANUAL, null));
        PersonService.Detail d = people.get(id);
        assertThat(d.person().personNo()).matches("P-\\d{6}");
        assertThat(d.person().nameWithInitials()).isEqualTo("A. B. PERERA");
        assertThat(d.person().fullName()).isEqualTo("Amal Bandara PERERA");
        assertThat(d.person().roles()).containsExactly(Role.EMPLOYEE);
        assertThat(d.file().versionNo()).isEqualTo(1);
        // Choices are stored exactly as the form spells them.
        assertThat(d.file().data().fields()).containsEntry("title", "Mr.").containsEntry("gender", "Male");

        assertThat(people.save(id, sheet(d.person().nicNo(), null), Source.SCAN, "From the scanned sheet", 1)).isEqualTo(2);
        assertThat(people.history(id)).extracting(v -> v.versionNo()).containsExactly(2, 1);
        // Someone working from version 1 cannot overwrite version 2 unseen.
        refused(() -> people.save(id, sheet(d.person().nicNo(), null), Source.MANUAL, null, 1)).hasMessageContaining("version 2");
    }

    @Test
    void dependantsAreKeptAsPersonsOfTheirOwn() {
        Long id = people.open(new Opening(Kind.EMPLOYEE, employeeNo(), null, sheet(nic(), Map.of(
                "spouse", List.of(Map.of("spouse_name", "K. PERERA", "spouse_dob", "1991-02-03")),
                "dependants", List.of(Map.of("dep_name", "Nimal Perera", "dep_relationship", "Son")))), Source.MANUAL, null));
        PersonService.Detail d = people.get(id);
        assertThat(d.relations()).extracting(PersonService.RelationDto::name, PersonService.RelationDto::relationship)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("K. PERERA", "Spouse"), org.assertj.core.groups.Tuple.tuple("Nimal Perera", "Son"));
        Long son = d.relations().stream().filter(r -> r.relationship().equals("Son")).findFirst().orElseThrow().personId();
        assertThat(people.get(son).person().roles()).containsExactly(Role.DEPENDANT);

        // Saving again with the same row keeps the same person; leaving a row out ends that link only.
        Map<String, String> sonRow = d.file().data().tables().get("dependants").getFirst();
        people.save(id, sheet(d.person().nicNo(), Map.of("dependants", List.of(sonRow))), Source.MANUAL, null, 1);
        assertThat(people.get(id).relations()).extracting(PersonService.RelationDto::personId).containsExactly(son);
    }

    @Test
    void theNicNumberBelongsToOnePerson() {
        String nic = nic();
        people.open(new Opening(Kind.CANDIDATE, null, "Investigation Officer", sheet(nic, null), Source.MANUAL, null));
        refused(() -> people.open(new Opening(Kind.CANDIDATE, null, null, sheet(nic, null), Source.MANUAL, null))).hasMessageContaining("already in personal file");
        refused(() -> people.open(new Opening(Kind.CANDIDATE, null, null, sheet("12345", null), Source.MANUAL, null))).hasMessageContaining("12 digits");
    }

    @Test
    void anAppointedCandidateKeepsTheirPersonNumber() {
        Long id = people.open(new Opening(Kind.CANDIDATE, null, "Driver", sheet(nic(), null), Source.MANUAL, null));
        String no = people.get(id).person().personNo();
        assertThat(people.get(id).person().roles()).containsExactly(Role.CANDIDATE);
        String employeeNo = employeeNo();
        people.appoint(id, employeeNo);
        PersonService.Summary s = people.get(id).person();
        assertThat(s.personNo()).isEqualTo(no);
        assertThat(s.roles()).containsExactly(Role.EMPLOYEE);
        assertThat(s.employeeNo()).isEqualTo(employeeNo);
        refused(() -> people.updateCandidate(id, Candidate.Status.WITHDRAWN, null)).hasMessageContaining("appointed already");
    }

    @Test
    void theMarriedDateIsKeptOnlyForTheMarried() {
        java.util.function.BiFunction<String, String, FileData> sheet = (status, date) -> new FileData(
                Map.of("last_name", "FERNANDO", "nic_no", nic(), "marital_status", status, "married_date", date), null);
        Long married = people.open(new Opening(Kind.CANDIDATE, null, null, sheet.apply("Married", "2015-06-20"), Source.MANUAL, null));
        assertThat(people.get(married).file().data().fields()).containsEntry("married_date", "2015-06-20");
        Long single = people.open(new Opening(Kind.CANDIDATE, null, null, sheet.apply("Single", "2015-06-20"), Source.MANUAL, null));
        assertThat(people.get(single).file().data().fields()).containsEntry("marital_status", "Single").doesNotContainKey("married_date");
    }

    @Test
    void theFormIsDataButItsNameQuestionStays() {
        PersonFormService.FieldDto last = form.form().stream().flatMap(s -> s.fields().stream()).filter(f -> f.code().equals("last_name")).findFirst().orElseThrow();
        refused(() -> form.updateField(last.id(), new PersonFormService.FieldInput(last.sectionId(), null, last.labelEn(), null, null, last.fieldType(),
                null, true, null, null, last.sortOrder(), false, null, null))).hasMessageContaining("cannot be switched off");

        Long section = form.form().getFirst().id();
        form.createField(new PersonFormService.FieldInput(section, "blood_group", "Blood group", null, null, PdsField.Type.CHOICE,
                List.of("A+", "B+", "O+"), false, List.of("Blood Group"), null, 9, true, null, null));
        refused(() -> people.open(new Opening(Kind.CANDIDATE, null, null,
                new FileData(Map.of("last_name", "SILVA", "blood_group", "Z"), null), Source.MANUAL, null))).hasMessageContaining("must be one of");
    }
}
