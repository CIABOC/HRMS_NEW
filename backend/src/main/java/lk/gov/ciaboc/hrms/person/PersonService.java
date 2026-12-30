package lk.gov.ciaboc.hrms.person;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentRepository;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.establishment.Employee;
import lk.gov.ciaboc.hrms.establishment.EmployeeRepository;
import lk.gov.ciaboc.hrms.person.PdsField.Core;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Personal files: the person, their versioned data sheet, the spouse and dependants it names, the parts they play
 * (candidate, employee, former employee, dependant) and the documents filed for them.
 */
@Service
@RequiredArgsConstructor
public class PersonService {

    public enum Role { CANDIDATE, EMPLOYEE, FORMER_EMPLOYEE, DEPENDANT }

    public enum Kind { CANDIDATE, EMPLOYEE }

    private static final int MAX_ROWS = 50;
    private static final int MAX_VALUE = 2000;

    private final PersonRepository persons;
    private final PersonFileVersionRepository versions;
    private final PersonRelationRepository relations;
    private final CandidateRepository candidates;
    private final PdsSectionRepository sections;
    private final PdsFieldRepository fields;
    private final DocumentTypeRepository documentTypes;
    private final PersonDocumentRepository documents;
    private final EmployeeRepository employees;
    private final AttachmentService attachments;
    private final AttachmentRepository attachmentRecords;
    private final AuditService audit;
    private final PersonAccess access;

    // ---- views ------------------------------------------------------------------------------------------------------

    public record Summary(Long id, String personNo, String nameWithInitials, String fullName, String nicNo, LocalDate dateOfBirth,
            String gender, List<Role> roles, Long employeeId, String employeeNo, String candidateStatus, int versionNo, Instant updatedAt) {}

    public record RelationDto(Long personId, String personNo, String name, String relationship, boolean namedHere) {}

    public record VersionDto(Long id, int versionNo, FileData data, PersonFileVersion.Source source, String note, String createdBy, Instant createdAt) {}

    public record Detail(Summary person, String appliedFor, List<RelationDto> relations, VersionDto file) {}

    @Transactional(readOnly = true)
    public List<Summary> list() {
        Map<Long, Employee> byPerson = employees.findAll().stream().filter(e -> e.getPersonId() != null)
                .collect(Collectors.toMap(Employee::getPersonId, Function.identity()));
        Map<Long, Candidate> candidateOf = candidates.findAll().stream().collect(Collectors.toMap(Candidate::getPersonId, Function.identity()));
        Set<Long> dependants = relations.findAll().stream().map(PersonRelation::getRelatedPersonId).collect(Collectors.toSet());
        Map<Long, Integer> latest = new HashMap<>();
        versions.latestNumbers().forEach(r -> latest.put((Long) r[0], (Integer) r[1]));
        Set<Long> visible = access.persons(Permission.PERSON_VIEW);
        return persons.findAll(Sort.by("personNo")).stream()
                .filter(p -> visible == null || visible.contains(p.getId()))
                .map(p -> summary(p, byPerson.get(p.getId()), candidateOf.get(p.getId()), dependants.contains(p.getId()), latest.getOrDefault(p.getId(), 0)))
                .toList();
    }

    @Transactional(readOnly = true)
    public Detail get(Long id) {
        access.require(Permission.PERSON_VIEW, id);
        Person p = person(id);
        Candidate c = candidates.findByPersonId(id).orElse(null);
        List<PersonRelation> mine = relations.findByPersonId(id);
        List<PersonRelation> of = relations.findByRelatedPersonId(id);
        Map<Long, Person> others = persons.findAllById(
                java.util.stream.Stream.concat(mine.stream().map(PersonRelation::getRelatedPersonId), of.stream().map(PersonRelation::getPersonId)).toList())
                .stream().collect(Collectors.toMap(Person::getId, Function.identity()));
        List<RelationDto> family = new ArrayList<>();
        mine.forEach(r -> family.add(relation(others.get(r.getRelatedPersonId()), r.getRelationship(), true)));
        of.forEach(r -> family.add(relation(others.get(r.getPersonId()), r.getRelationship() + " of", false)));
        PersonFileVersion v = versions.findFirstByPersonIdOrderByVersionNoDesc(id).orElse(null);
        return new Detail(summary(p, employees.findByPersonId(id).orElse(null), c, !of.isEmpty(), v == null ? 0 : v.getVersionNo()),
                c == null ? null : c.getAppliedFor(), family, v == null ? null : dto(v));
    }

    @Transactional(readOnly = true)
    public List<PersonFileVersionRepository.Info> history(Long id) {
        access.require(Permission.PERSON_VIEW, id);
        person(id);
        return versions.findByPersonIdOrderByVersionNoDesc(id);
    }

    @Transactional(readOnly = true)
    public VersionDto version(Long id, int versionNo) {
        access.require(Permission.PERSON_VIEW, id);
        return dto(versions.findByPersonIdAndVersionNo(id, versionNo).orElseThrow(() -> new NotFoundException("Data sheet version", (long) versionNo)));
    }

    // ---- opening a file and saving the data sheet --------------------------------------------------------------------

    public record Opening(Kind kind, String employeeNo, String appliedFor, FileData data, PersonFileVersion.Source source, String note) {}

    /** Opens a personal file for a new candidate or employee, with the first version of their data sheet. */
    @Transactional
    public Long open(Opening in) {
        access.requireEverywhere(Permission.PERSON_EDIT, "open a personal file for someone who is not yet posted to a unit");
        if (in.kind() == null) throw new BusinessException("Choose whether this is a candidate or an employee.");
        String employeeNo = in.employeeNo() == null ? "" : in.employeeNo().trim().toUpperCase();
        if (in.kind() == Kind.EMPLOYEE) {
            if (employeeNo.isEmpty()) throw new BusinessException("Enter the employee number.");
            if (employees.existsByEmployeeNoIgnoreCase(employeeNo)) throw new BusinessException("Employee number " + employeeNo + " is already in use.");
        }
        Person p = newPerson("(new)", "(new)");
        saveFile(p, in.data(), in.source(), in.note(), 0, true);
        if (in.kind() == Kind.EMPLOYEE) {
            employ(p, employeeNo);
        } else {
            Candidate c = new Candidate();
            c.setPersonId(p.getId());
            c.setAppliedFor(trim(in.appliedFor(), 200));
            c.setCreatedBy(CurrentUser.name());
            candidates.save(c);
        }
        audit.record("CREATE", "Person", p.getId(), "Opened personal file " + p.getPersonNo() + " for a new " + in.kind().name().toLowerCase());
        return p.getId();
    }

    /** Saves the data sheet as a new version. baseVersion is the version the user started from. */
    @Transactional
    public int save(Long id, FileData data, PersonFileVersion.Source source, String note, int baseVersion) {
        access.require(Permission.PERSON_EDIT, id);
        return saveFile(person(id), data, source, note, baseVersion, false);
    }

    /** A person with a number and nothing else yet, such as for an employee registered on the Employees page. */
    @Transactional
    public Person newPerson(String fullName, String nameWithInitials) {
        Person p = new Person();
        p.setPersonNo("P-%06d".formatted(persons.nextNumber()));
        p.setFullName(fullName);
        p.setNameWithInitials(nameWithInitials);
        p.setCreatedBy(CurrentUser.name());
        return persons.saveAndFlush(p);
    }

    private int saveFile(Person p, FileData raw, PersonFileVersion.Source source, String note, int baseVersion, boolean first) {
        int current = versions.findFirstByPersonIdOrderByVersionNoDesc(p.getId()).map(PersonFileVersion::getVersionNo).orElse(0);
        if (current != baseVersion) {
            throw new BusinessException("Someone saved this data sheet (version " + current + ") while you were working on it. "
                    + "Open it again to see their changes, then make yours.");
        }
        Form form = form();
        FileData data = clean(raw == null ? new FileData(null, null) : raw, form);
        List<String> issues = validate(data, form);
        if (!issues.isEmpty()) throw new BusinessException(issues);

        applyCore(p, data, form);
        data = linkPersons(p, data, form);

        PersonFileVersion v = new PersonFileVersion();
        v.setPersonId(p.getId());
        v.setVersionNo(current + 1);
        v.setData(data);
        v.setSource(source == null ? PersonFileVersion.Source.MANUAL : source);
        v.setNote(trim(note, 500));
        v.setCreatedBy(CurrentUser.name());
        versions.save(v);
        if (!first) {
            audit.record("UPDATE", "Person", p.getId(), "Saved version " + v.getVersionNo() + " of personal file " + p.getPersonNo()
                    + (v.getSource() == PersonFileVersion.Source.SCAN ? " (filled from a scan)" : ""));
        }
        return v.getVersionNo();
    }

    /** The form as it is now, including what has been switched off, so that old answers are kept. */
    private record Form(List<PdsSection> sections, Map<Long, List<PdsField>> fieldsOf) {
        PdsSection section(String code) {
            return sections.stream().filter(s -> s.getCode().equals(code)).findFirst().orElse(null);
        }

        Optional<PdsField> core(Core core) {
            return sections.stream().filter(s -> s.getKind() == PdsSection.Kind.FIELDS)
                    .flatMap(s -> fieldsOf.getOrDefault(s.getId(), List.of()).stream()).filter(f -> f.getCore() == core).findFirst();
        }

        Optional<PdsField> core(PdsSection s, Core core) {
            return fieldsOf.getOrDefault(s.getId(), List.of()).stream().filter(f -> f.getCore() == core).findFirst();
        }
    }

    private Form form() {
        return new Form(sections.findAll(Sort.by("sortOrder", "id")),
                fields.findAll(Sort.by("sortOrder", "id")).stream().collect(Collectors.groupingBy(PdsField::getSectionId)));
    }

    /** Keeps only answers to questions the form has (or had), trimmed and without blanks. */
    private static FileData clean(FileData in, Form form) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, List<Map<String, String>>> tables = new LinkedHashMap<>();
        for (PdsSection s : form.sections()) {
            List<PdsField> list = form.fieldsOf().getOrDefault(s.getId(), List.of());
            if (s.getKind() == PdsSection.Kind.FIELDS) {
                list.forEach(f -> put(out, f.getCode(), in.fields().get(f.getCode())));
            } else {
                List<Map<String, String>> rows = new ArrayList<>();
                for (Map<String, String> row : in.tables().getOrDefault(s.getCode(), List.of())) {
                    if (row == null) continue;
                    Map<String, String> r = new LinkedHashMap<>();
                    list.forEach(f -> put(r, f.getCode(), row.get(f.getCode())));
                    dropHidden(r, list);
                    if (r.isEmpty()) continue;
                    if (s.isLinksPersons()) put(r, FileData.PERSON_ID, row.get(FileData.PERSON_ID));
                    rows.add(r);
                }
                if (rows.size() > MAX_ROWS) throw new BusinessException(s.getTitleEn() + " can have at most " + MAX_ROWS + " rows.");
                if (!rows.isEmpty()) tables.put(s.getCode(), rows);
            }
        }
        dropHidden(out, form.fieldsOf().values().stream().flatMap(List::stream)
                .filter(f -> form.sections().stream().anyMatch(s -> s.getId().equals(f.getSectionId()) && s.getKind() == PdsSection.Kind.FIELDS)).toList());
        return new FileData(out, tables);
    }

    /** Whether a question is shown, given the other answers beside it. */
    static boolean shown(PdsField f, Map<String, String> values) {
        if (f.getShowIfField() == null) return true;
        String other = values.get(f.getShowIfField());
        return other != null && lines(f.getShowIfValues()).stream().anyMatch(v -> v.equalsIgnoreCase(other));
    }

    /** A hidden answer is not kept: one that no longer applies, such as a married date after the status became Single. */
    private static void dropHidden(Map<String, String> values, List<PdsField> list) {
        for (int pass = 0; pass < 3; pass++) list.forEach(f -> { if (!shown(f, values)) values.remove(f.getCode()); });
    }

    private static void put(Map<String, String> m, String key, String value) {
        if (value == null) return;
        String v = value.strip();
        if (v.isEmpty()) return;
        if (v.length() > MAX_VALUE) throw new BusinessException("An answer can be at most " + MAX_VALUE + " characters long.");
        m.put(key, v);
    }

    private static List<String> validate(FileData data, Form form) {
        List<String> issues = new ArrayList<>();
        for (PdsSection s : form.sections()) {
            List<PdsField> list = form.fieldsOf().getOrDefault(s.getId(), List.of());
            if (s.getKind() == PdsSection.Kind.FIELDS) {
                for (PdsField f : list) check(f, data.fields(), f.getLabelEn(), issues);
            } else {
                List<Map<String, String>> rows = data.tables().getOrDefault(s.getCode(), List.of());
                for (int i = 0; i < rows.size(); i++) {
                    for (PdsField f : list) check(f, rows.get(i), s.getTitleEn() + ", row " + (i + 1) + ": " + f.getLabelEn(), issues);
                }
            }
        }
        return issues;
    }

    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final java.util.regex.Pattern PHONE = java.util.regex.Pattern.compile("[0-9+()\\-\\s]{3,25}");
    private static final java.util.regex.Pattern NIC = java.util.regex.Pattern.compile("[0-9]{9}[VvXx]|[0-9]{12}");

    /** Checks one answer and writes back its tidy form (the exact choice, an upper-case NIC number). */
    private static void check(PdsField f, Map<String, String> values, String label, List<String> issues) {
        String v = values.get(f.getCode());
        if (v == null) {
            if (f.isRequired() && f.isActive() && shown(f, values)) issues.add("Enter " + label + ".");
            return;
        }
        switch (f.getFieldType()) {
            case DATE -> {
                try {
                    LocalDate.parse(v);
                } catch (DateTimeParseException e) {
                    issues.add(label + " must be a date, such as 1990/12/31.");
                }
            }
            case NUMBER -> {
                try {
                    new BigDecimal(v.replace(",", ""));
                    values.put(f.getCode(), v.replace(",", ""));
                } catch (NumberFormatException e) {
                    issues.add(label + " must be a number.");
                }
            }
            case EMAIL -> { if (!EMAIL.matcher(v).matches()) issues.add(label + " is not an e-mail address."); }
            case PHONE -> { if (!PHONE.matcher(v).matches()) issues.add(label + " is not a telephone number."); }
            case YES_NO -> {
                if (v.equalsIgnoreCase("yes")) values.put(f.getCode(), "Yes");
                else if (v.equalsIgnoreCase("no")) values.put(f.getCode(), "No");
                else issues.add(label + " must be Yes or No.");
            }
            case CHOICE -> {
                Optional<String> match = options(f).stream().filter(o -> o.equalsIgnoreCase(v)).findFirst();
                if (match.isPresent()) values.put(f.getCode(), match.get());
                else issues.add(label + " must be one of: " + String.join(", ", options(f)) + ".");
            }
            default -> { }
        }
        if (f.getCore() == Core.NIC_NO) {
            if (NIC.matcher(v).matches()) values.put(f.getCode(), v.toUpperCase());
            else issues.add(label + " must be 9 digits and V or X, or 12 digits.");
        }
    }

    static List<String> options(PdsField f) {
        return lines(f.getOptions());
    }

    static List<String> lines(String text) {
        return text == null ? List.of() : Arrays.stream(text.split("\\R")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /** Copies the name, gender, birth date and identity numbers on to the person record. */
    private void applyCore(Person p, FileData data, Form form) {
        Function<Core, String> value = core -> form.core(core).map(f -> data.fields().get(f.getCode())).orElse(null);
        String last = value.apply(Core.LAST_NAME);
        if (last == null) throw new BusinessException("Enter the last name.");
        p.setTitle(trim(value.apply(Core.TITLE), 20));
        p.setLastName(trim(last, 150));
        p.setInitials(trim(value.apply(Core.INITIALS), 60));
        p.setNamesByInitials(trim(value.apply(Core.NAMES_BY_INITIALS), 250));
        p.setFullName(trim(join(p.getNamesByInitials(), p.getLastName()), 250));
        p.setNameWithInitials(trim(join(p.getInitials(), p.getLastName()), 200));
        p.setGender(trim(value.apply(Core.GENDER), 20));
        String dob = value.apply(Core.DATE_OF_BIRTH);
        p.setDateOfBirth(dob == null ? null : LocalDate.parse(dob));
        p.setPassportNo(trim(value.apply(Core.PASSPORT_NO), 30));
        String nic = value.apply(Core.NIC_NO);
        if (nic != null) {
            persons.findByNicNoIgnoreCase(nic).filter(o -> !o.getId().equals(p.getId())).ifPresent(o -> {
                throw new BusinessException("NIC number " + nic + " is already in personal file " + o.getPersonNo() + " (" + o.getNameWithInitials() + ").");
            });
        }
        p.setNicNo(nic);
        p.setUpdatedAt(Instant.now());
        persons.saveAndFlush(p);
        employees.findByPersonId(p.getId()).ifPresent(e -> {
            e.setFullName(p.getFullName());
            e.setNameWithInitials(p.getNameWithInitials());
            employees.save(e);
        });
    }

    /**
     * Makes each spouse and dependant row a person of their own, linked to this file. Rows that are gone end the link;
     * the person's record stays, as other files or documents may name them.
     */
    private FileData linkPersons(Person owner, FileData data, Form form) {
        Map<String, List<Map<String, String>>> tables = new LinkedHashMap<>(data.tables());
        List<PersonRelation> existing = relations.findByPersonId(owner.getId());
        Set<Long> kept = new HashSet<>();
        for (PdsSection s : form.sections()) {
            if (!s.isLinksPersons()) continue;
            Optional<PdsField> nameField = form.core(s, Core.PERSON_NAME);
            Optional<PdsField> dobField = form.core(s, Core.PERSON_DOB);
            Optional<PdsField> relField = form.core(s, Core.RELATIONSHIP);
            if (nameField.isEmpty()) continue;
            List<Map<String, String>> rows = new ArrayList<>();
            for (Map<String, String> row : tables.getOrDefault(s.getCode(), List.of())) {
                Map<String, String> r = new LinkedHashMap<>(row);
                String name = r.get(nameField.get().getCode());
                if (name == null) throw new BusinessException(s.getTitleEn() + ": enter the " + nameField.get().getLabelEn().toLowerCase() + " in every row.");
                String dob = dobField.map(f -> r.get(f.getCode())).orElse(null);
                String relationship = trim(relField.map(f -> r.get(f.getCode())).orElse(s.getRelationship() == null ? "Family member" : s.getRelationship()), 60);
                Long given = parseId(r.get(FileData.PERSON_ID));
                PersonRelation link = existing.stream().filter(x -> x.getRelatedPersonId().equals(given) && x.getSectionCode().equals(s.getCode()))
                        .findFirst().orElse(null);
                Person related;
                if (link == null) {
                    related = newPerson(trim(name, 250), trim(name, 200));
                    link = new PersonRelation();
                    link.setPersonId(owner.getId());
                    link.setRelatedPersonId(related.getId());
                    link.setSectionCode(s.getCode());
                    link.setCreatedBy(CurrentUser.name());
                } else {
                    related = person(link.getRelatedPersonId());
                    // A dependant who has a data sheet of their own keeps the name written there.
                    if (versions.findFirstByPersonIdOrderByVersionNoDesc(related.getId()).isEmpty()) {
                        related.setFullName(trim(name, 250));
                        related.setNameWithInitials(trim(name, 200));
                    }
                }
                if (related.getDateOfBirth() == null && dob != null) related.setDateOfBirth(LocalDate.parse(dob));
                related.setUpdatedAt(Instant.now());
                persons.save(related);
                link.setRelationship(relationship);
                relations.save(link);
                if (!kept.add(related.getId())) throw new BusinessException(related.getNameWithInitials() + " is listed twice.");
                r.put(FileData.PERSON_ID, String.valueOf(related.getId()));
                rows.add(r);
            }
            if (!rows.isEmpty()) tables.put(s.getCode(), rows);
        }
        existing.stream().filter(x -> !kept.contains(x.getRelatedPersonId())).forEach(relations::delete);
        return new FileData(data.fields(), tables);
    }

    // ---- candidates and employees --------------------------------------------------------------------------------------

    /** Appoints a candidate: the same person, now with an employee number. */
    @Transactional
    public void appoint(Long id, String employeeNo) {
        access.requireEverywhere(Permission.PERSON_EDIT, "appoint a candidate");
        access.requireEverywhere(Permission.ESTABLISHMENT_EDIT, "appoint a candidate");
        Person p = person(id);
        String no = employeeNo == null ? "" : employeeNo.trim().toUpperCase();
        if (no.isEmpty()) throw new BusinessException("Enter the employee number.");
        if (employees.findByPersonId(id).isPresent()) throw new BusinessException(p.getNameWithInitials() + " is already an employee.");
        if (employees.existsByEmployeeNoIgnoreCase(no)) throw new BusinessException("Employee number " + no + " is already in use.");
        employ(p, no);
        candidates.findByPersonId(id).ifPresent(c -> {
            c.setStatus(Candidate.Status.APPOINTED);
            candidates.save(c);
        });
        audit.record("APPOINT", "Person", id, "Appointed " + p.getPersonNo() + " as employee " + no);
    }

    @Transactional
    public void updateCandidate(Long id, Candidate.Status status, String appliedFor) {
        access.requireEverywhere(Permission.PERSON_EDIT, "change a candidate's details");
        Candidate c = candidates.findByPersonId(id).orElseThrow(() -> new BusinessException("This person is not a candidate."));
        if (c.getStatus() == Candidate.Status.APPOINTED) throw new BusinessException("This candidate has been appointed already.");
        if (status == Candidate.Status.APPOINTED) throw new BusinessException("Appoint a candidate with an employee number.");
        if (status != null) c.setStatus(status);
        c.setAppliedFor(trim(appliedFor, 200));
        candidates.save(c);
        audit.record("UPDATE", "Candidate", c.getId(), "Updated candidate " + person(id).getPersonNo());
    }

    private void employ(Person p, String employeeNo) {
        Employee e = new Employee();
        e.setEmployeeNo(employeeNo);
        e.setPersonId(p.getId());
        e.setFullName(p.getFullName());
        e.setNameWithInitials(p.getNameWithInitials());
        employees.saveAndFlush(e);
    }

    // ---- documents ---------------------------------------------------------------------------------------------------------

    /**
     * A document in a personal file. For a restricted document seen by someone without PERSON_RESTRICTED, only its kind
     * and date are given: its reference, remarks and pages are withheld.
     */
    public record DocumentDto(Long id, Long documentTypeId, LocalDate documentDate, String referenceNo, String remarks, String createdBy,
            Instant createdAt, List<AttachmentRepository.Info> files, boolean restricted, boolean withheld, String voidedBy, Instant voidedAt,
            String voidReason) {}

    @Transactional(readOnly = true)
    public List<DocumentDto> documents(Long id) {
        access.require(Permission.PERSON_VIEW, id);
        person(id);
        boolean seesRestricted = access.covers(Permission.PERSON_RESTRICTED, id);
        Set<Long> restrictedTypes = documentTypes.findAll().stream().filter(DocumentType::isRestricted).map(DocumentType::getId)
                .collect(Collectors.toSet());
        return documents.findByPersonIdOrderById(id).stream().map(d -> {
            boolean restricted = restrictedTypes.contains(d.getDocumentTypeId());
            boolean withheld = restricted && !seesRestricted;
            return new DocumentDto(d.getId(), d.getDocumentTypeId(), d.getDocumentDate(), withheld ? null : d.getReferenceNo(),
                    withheld ? null : d.getRemarks(), d.getCreatedBy(), d.getCreatedAt(),
                    withheld ? List.of() : attachmentRecords.findByOwnerTypeAndOwnerIdOrderById(Attachment.OwnerType.PERSON_DOCUMENT, d.getId()),
                    restricted, withheld, d.getVoidedBy(), d.getVoidedAt(), withheld ? null : d.getVoidReason());
        }).toList();
    }

    public record DocumentInput(Long documentTypeId, LocalDate documentDate, String referenceNo, String remarks) {}

    @Transactional
    public Long file(Long id, DocumentInput in, String fileName, byte[] content) {
        access.require(Permission.PERSON_EDIT, id);
        Person p = person(id);
        DocumentType type = documentTypes.findById(in.documentTypeId() == null ? -1 : in.documentTypeId())
                .orElseThrow(() -> new BusinessException("Choose the kind of document."));
        if (!type.isActive()) throw new BusinessException(type.getNameEn() + " is no longer in use.");
        requireRestricted(type, id);
        PersonDocument d = new PersonDocument();
        d.setPersonId(id);
        d.setDocumentTypeId(type.getId());
        d.setDocumentDate(in.documentDate());
        d.setReferenceNo(trim(in.referenceNo(), 120));
        d.setRemarks(trim(in.remarks(), 1000));
        d.setCreatedBy(CurrentUser.name());
        documents.save(d);
        Upload u = format(type, fileName, content);
        attachments.store(Attachment.OwnerType.PERSON_DOCUMENT, d.getId(), p.getPersonNo() + " / " + type.getCode(), u.name(), u.content());
        return d.getId();
    }

    @Transactional
    public void addPage(Long id, Long documentId, String fileName, byte[] content) {
        access.require(Permission.PERSON_EDIT, id);
        PersonDocument d = document(id, documentId);
        if (d.isVoided()) throw new BusinessException("This document has been voided, so no pages can be added to it.");
        DocumentType type = documentTypes.findById(d.getDocumentTypeId()).orElseThrow();
        requireRestricted(type, id);
        Upload u = format(type, fileName, content);
        attachments.store(Attachment.OwnerType.PERSON_DOCUMENT, d.getId(), person(id).getPersonNo(), u.name(), u.content());
    }

    private void requireRestricted(DocumentType type, Long personId) {
        if (type.isRestricted() && !access.covers(Permission.PERSON_RESTRICTED, personId)) {
            throw new lk.gov.ciaboc.hrms.common.OutOfScopeException(type.getNameEn() + " is a restricted document. You do not have permission to see or file it.");
        }
    }

    private record Upload(String name, byte[] content) {}

    /** Documents that must be PDF are kept as PDF: a scanned page image is converted to a one-page PDF. */
    private static Upload format(DocumentType type, String fileName, byte[] content) {
        if (type.getFileFormat() != DocumentType.FileFormat.PDF || lk.gov.ciaboc.hrms.common.ImagePdf.isPdf(content)) {
            return new Upload(fileName, content);
        }
        String base = fileName == null || fileName.isBlank() ? "scan" : fileName.replaceFirst("\\.[A-Za-z0-9]{1,5}$", "");
        return new Upload(base + ".pdf", lk.gov.ciaboc.hrms.common.ImagePdf.fromImage(content));
    }

    @Transactional
    public Attachment page(Long id, Long documentId, Long fileId) {
        access.require(Permission.PERSON_VIEW, id);
        PersonDocument d = document(id, documentId);
        requireRestricted(documentTypes.findById(d.getDocumentTypeId()).orElseThrow(), id);
        return attachments.find(Attachment.OwnerType.PERSON_DOCUMENT, d.getId(), fileId);
    }

    /** A document filed by mistake is voided with a reason. It and its pages are kept and can still be opened. */
    @Transactional
    public void voidDocument(Long id, Long documentId, String reason) {
        access.require(Permission.PERSON_EDIT, id);
        PersonDocument d = document(id, documentId);
        requireRestricted(documentTypes.findById(d.getDocumentTypeId()).orElseThrow(), id);
        if (d.isVoided()) throw new BusinessException("This document was voided already.");
        String why = trim(reason, 1000);
        if (why == null) throw new BusinessException("Enter the reason for voiding this document.");
        d.setVoidedBy(CurrentUser.name());
        d.setVoidedAt(Instant.now());
        d.setVoidReason(why);
        documents.save(d);
        audit.record("VOID", "PersonDocument", d.getId(), "Voided a document in personal file " + person(id).getPersonNo(), why, null);
    }

    // ---- helpers --------------------------------------------------------------------------------------------------------

    private PersonDocument document(Long personId, Long documentId) {
        return documents.findById(documentId).filter(d -> d.getPersonId().equals(personId))
                .orElseThrow(() -> new NotFoundException("Document", documentId));
    }

    Person person(Long id) {
        return persons.findById(id).orElseThrow(() -> new NotFoundException("Personal file", id));
    }

    private Summary summary(Person p, Employee e, Candidate c, boolean dependant, int versionNo) {
        List<Role> roles = new ArrayList<>();
        if (c != null && c.getStatus() == Candidate.Status.ACTIVE) roles.add(Role.CANDIDATE);
        if (e != null) roles.add(e.isActive() ? Role.EMPLOYEE : Role.FORMER_EMPLOYEE);
        if (dependant) roles.add(Role.DEPENDANT);
        return new Summary(p.getId(), p.getPersonNo(), p.getNameWithInitials(), p.getFullName(), p.getNicNo(), p.getDateOfBirth(), p.getGender(),
                roles, e == null ? null : e.getId(), e == null ? null : e.getEmployeeNo(), c == null ? null : c.getStatus().name(), versionNo, p.getUpdatedAt());
    }

    private static RelationDto relation(Person other, String relationship, boolean namedHere) {
        return new RelationDto(other.getId(), other.getPersonNo(), other.getNameWithInitials(), relationship, namedHere);
    }

    private static VersionDto dto(PersonFileVersion v) {
        return new VersionDto(v.getId(), v.getVersionNo(), v.getData(), v.getSource(), v.getNote(), v.getCreatedBy(), v.getCreatedAt());
    }

    private static Long parseId(String s) {
        try {
            return s == null ? null : Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String join(String a, String b) {
        return ((a == null ? "" : a) + " " + (b == null ? "" : b)).strip();
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.strip();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }
}
