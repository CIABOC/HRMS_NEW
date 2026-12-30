package lk.gov.ciaboc.hrms.person;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The personal data sheet form and the document checklist, which administrators change here instead of in the code.
 * Answers are stored under field codes, so a code never changes and nothing is deleted: a question or section that
 * is no longer wanted is switched off, and the answers already given to it are kept.
 */
@Service
@RequiredArgsConstructor
public class PersonFormService {

    private static final String CODE = "[a-z][a-z0-9_]{0,59}";

    private final PdsSectionRepository sections;
    private final PdsFieldRepository fields;
    private final DocumentTypeRepository documentTypes;
    private final AuditService audit;

    public record FieldDto(Long id, Long sectionId, String code, String labelEn, String labelSi, String labelTa, PdsField.Type fieldType,
            List<String> options, boolean required, PdsField.Core core, List<String> scanLabels, String help, int sortOrder, boolean active,
            String showIfField, List<String> showIfValues) {}

    public record SectionDto(Long id, String code, String titleEn, String titleSi, String titleTa, PdsSection.Kind kind, boolean linksPersons,
            String relationship, String help, int sortOrder, boolean active, List<FieldDto> fields) {}

    public record DocumentTypeDto(Long id, String code, String nameEn, String nameSi, String nameTa, Long parentId, boolean required, String help,
            int sortOrder, boolean active, DocumentType.FileFormat fileFormat, boolean restricted) {}

    @Transactional(readOnly = true)
    public List<SectionDto> form() {
        Map<Long, List<FieldDto>> byS = fields.findAll(Sort.by("sortOrder", "id")).stream().map(PersonFormService::dto)
                .collect(Collectors.groupingBy(FieldDto::sectionId));
        return sections.findAll(Sort.by("sortOrder", "id")).stream().map(s -> new SectionDto(s.getId(), s.getCode(), s.getTitleEn(), s.getTitleSi(),
                s.getTitleTa(), s.getKind(), s.isLinksPersons(), s.getRelationship(), s.getHelp(), s.getSortOrder(), s.isActive(),
                byS.getOrDefault(s.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentTypeDto> documentTypes() {
        return documentTypes.findAll(Sort.by("sortOrder", "code")).stream().map(d -> new DocumentTypeDto(d.getId(), d.getCode(), d.getNameEn(),
                d.getNameSi(), d.getNameTa(), d.getParentId(), d.isRequired(), d.getHelp(), d.getSortOrder(), d.isActive(), d.getFileFormat(), d.isRestricted())).toList();
    }

    // ---- sections ------------------------------------------------------------------------------------------------------

    public record SectionInput(String code, String titleEn, String titleSi, String titleTa, PdsSection.Kind kind, boolean linksPersons,
            String relationship, String help, int sortOrder, boolean active) {}

    @Transactional
    public void createSection(SectionInput in) {
        String code = code(in.code());
        if (sections.existsByCodeIgnoreCase(code)) throw new BusinessException("The section code " + code + " is already in use.");
        if (in.kind() == null) throw new BusinessException("Choose whether the section has single answers or a table of rows.");
        if (in.linksPersons() && in.kind() != PdsSection.Kind.TABLE) throw new BusinessException("Only a table can list family members.");
        PdsSection s = new PdsSection();
        s.setCode(code);
        s.setKind(in.kind());
        s.setLinksPersons(in.linksPersons());
        section(s, in);
        audit.record("CREATE", "PdsSection", s.getId(), "Added section " + s.getTitleEn() + " to the personal data sheet");
    }

    /** The code, kind and family link of a section are fixed: answers are stored by them. */
    @Transactional
    public void updateSection(Long id, SectionInput in) {
        PdsSection s = sections.findById(id).orElseThrow(() -> new NotFoundException("Section", id));
        section(s, in);
        audit.record("UPDATE", "PdsSection", id, "Changed section " + s.getTitleEn() + " of the personal data sheet");
    }

    private void section(PdsSection s, SectionInput in) {
        s.setTitleEn(text(in.titleEn(), 200, "Enter the section title."));
        s.setTitleSi(opt(in.titleSi(), 200));
        s.setTitleTa(opt(in.titleTa(), 200));
        s.setRelationship(opt(in.relationship(), 60));
        s.setHelp(opt(in.help(), 500));
        s.setSortOrder(in.sortOrder());
        s.setActive(in.active());
        sections.save(s);
    }

    // ---- fields -----------------------------------------------------------------------------------------------------------

    public record FieldInput(Long sectionId, String code, String labelEn, String labelSi, String labelTa, PdsField.Type fieldType, List<String> options,
            boolean required, List<String> scanLabels, String help, int sortOrder, boolean active, String showIfField, List<String> showIfValues) {}

    @Transactional
    public void createField(FieldInput in) {
        String code = code(in.code());
        if (code.equals(FileData.PERSON_ID.toLowerCase()) || fields.existsByCodeIgnoreCase(code)) {
            throw new BusinessException("The field code " + code + " is already in use.");
        }
        PdsSection s = sections.findById(in.sectionId() == null ? -1 : in.sectionId()).orElseThrow(() -> new BusinessException("Choose the section."));
        PdsField f = new PdsField();
        f.setSectionId(s.getId());
        f.setCode(code);
        field(f, in);
        audit.record("CREATE", "PdsField", f.getId(), "Added question " + f.getLabelEn() + " to " + s.getTitleEn());
    }

    /**
     * The code and section of a question are fixed. A question that keeps the person record up to date (its core) keeps
     * its type and stays in use; the name stays required.
     */
    @Transactional
    public void updateField(Long id, FieldInput in) {
        PdsField f = fields.findById(id).orElseThrow(() -> new NotFoundException("Question", id));
        if (f.getCore() != null) {
            if (in.fieldType() != f.getFieldType()) throw new BusinessException(f.getLabelEn() + " is used for the person record, so its type cannot change.");
            if (!in.active()) throw new BusinessException(f.getLabelEn() + " is used for the person record, so it cannot be switched off.");
            if (!in.required() && (f.getCore() == PdsField.Core.LAST_NAME || f.getCore() == PdsField.Core.PERSON_NAME)) {
                throw new BusinessException(f.getLabelEn() + " names the person, so it must stay required.");
            }
        }
        field(f, in);
        audit.record("UPDATE", "PdsField", id, "Changed question " + f.getLabelEn() + " of the personal data sheet");
    }

    private void field(PdsField f, FieldInput in) {
        if (in.fieldType() == null) throw new BusinessException("Choose the kind of answer.");
        List<String> options = in.options() == null ? List.of() : in.options().stream().map(String::strip).filter(o -> !o.isEmpty()).distinct().toList();
        if (in.fieldType() == PdsField.Type.CHOICE && options.isEmpty()) throw new BusinessException("Enter the choices, one per line.");
        f.setLabelEn(text(in.labelEn(), 200, "Enter the question."));
        f.setLabelSi(opt(in.labelSi(), 200));
        f.setLabelTa(opt(in.labelTa(), 200));
        f.setFieldType(in.fieldType());
        f.setOptions(in.fieldType() == PdsField.Type.CHOICE ? String.join("\n", options) : null);
        f.setRequired(in.required());
        f.setScanLabels(in.scanLabels() == null ? null
                : opt(in.scanLabels().stream().map(String::strip).filter(l -> !l.isEmpty()).collect(Collectors.joining("\n")), 2000));
        f.setHelp(opt(in.help(), 500));
        f.setSortOrder(in.sortOrder());
        f.setActive(in.active());
        condition(f, in);
        fields.save(f);
    }

    /** "Show only when": the other question must offer choices, and sit beside this one (in a table, in the same table). */
    private void condition(PdsField f, FieldInput in) {
        String code = in.showIfField() == null || in.showIfField().isBlank() ? null : in.showIfField().strip();
        if (code == null) {
            f.setShowIfField(null);
            f.setShowIfValues(null);
            return;
        }
        if (f.getCore() != null) throw new BusinessException(f.getLabelEn() + " is used for the person record, so it is always shown.");
        PdsField other = fields.findAll().stream().filter(x -> x.getCode().equals(code)).findFirst()
                .orElseThrow(() -> new BusinessException("Choose the question it depends on."));
        if (other.getCode().equals(f.getCode())) throw new BusinessException("A question cannot depend on itself.");
        if (other.getFieldType() != PdsField.Type.CHOICE && other.getFieldType() != PdsField.Type.YES_NO) {
            throw new BusinessException("A question can only depend on a question with choices or Yes / No.");
        }
        PdsSection mine = sections.findById(f.getSectionId()).orElseThrow();
        PdsSection theirs = sections.findById(other.getSectionId()).orElseThrow();
        if (mine.getKind() == PdsSection.Kind.TABLE ? !mine.getId().equals(theirs.getId()) : theirs.getKind() != PdsSection.Kind.FIELDS) {
            throw new BusinessException("In a table, a question can only depend on a question in the same table.");
        }
        List<String> allowed = other.getFieldType() == PdsField.Type.YES_NO ? List.of("Yes", "No") : PersonService.options(other);
        List<String> values = in.showIfValues() == null ? List.of()
                : in.showIfValues().stream().map(String::strip).filter(v -> allowed.stream().anyMatch(a -> a.equalsIgnoreCase(v))).distinct().toList();
        if (values.isEmpty()) throw new BusinessException("Choose the answers of " + other.getLabelEn() + " that show this question.");
        f.setShowIfField(other.getCode());
        f.setShowIfValues(String.join("\n", values));
    }

    // ---- document checklist ----------------------------------------------------------------------------------------------

    public record DocumentTypeInput(String code, String nameEn, String nameSi, String nameTa, Long parentId, boolean required, String help,
            int sortOrder, boolean active, DocumentType.FileFormat fileFormat, boolean restricted) {}

    @Transactional
    public void createDocumentType(DocumentTypeInput in) {
        String code = in.code() == null ? "" : in.code().strip();
        if (!code.matches("[A-Za-z0-9_.\\-]{1,30}")) throw new BusinessException("Enter a code of up to 30 letters, digits or _ . - characters.");
        if (documentTypes.existsByCodeIgnoreCase(code)) throw new BusinessException("The document code " + code + " is already in use.");
        DocumentType d = new DocumentType();
        d.setCode(code);
        documentType(d, in);
        audit.record("CREATE", "DocumentType", d.getId(), "Added " + d.getNameEn() + " to the personal file checklist");
    }

    @Transactional
    public void updateDocumentType(Long id, DocumentTypeInput in) {
        DocumentType d = documentTypes.findById(id).orElseThrow(() -> new NotFoundException("Document kind", id));
        documentType(d, in);
        audit.record("UPDATE", "DocumentType", id, "Changed " + d.getNameEn() + " in the personal file checklist");
    }

    private void documentType(DocumentType d, DocumentTypeInput in) {
        if (in.parentId() != null) {
            DocumentType parent = documentTypes.findById(in.parentId()).orElseThrow(() -> new BusinessException("Choose the heading it belongs under."));
            if (parent.getId().equals(d.getId()) || parent.getParentId() != null) {
                throw new BusinessException("A document can only be placed under a top-level heading.");
            }
            if (d.getId() != null && documentTypes.findAll().stream().anyMatch(x -> d.getId().equals(x.getParentId()))) {
                throw new BusinessException(d.getNameEn() + " has items under it, so it must stay a top-level heading.");
            }
        }
        d.setNameEn(text(in.nameEn(), 250, "Enter the name of the document."));
        d.setNameSi(opt(in.nameSi(), 250));
        d.setNameTa(opt(in.nameTa(), 250));
        d.setParentId(in.parentId());
        d.setRequired(in.required());
        d.setRestricted(in.restricted());
        d.setFileFormat(in.fileFormat() == null ? DocumentType.FileFormat.PDF : in.fileFormat());
        d.setHelp(opt(in.help(), 500));
        d.setSortOrder(in.sortOrder());
        d.setActive(in.active());
        documentTypes.save(d);
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------------

    private static FieldDto dto(PdsField f) {
        return new FieldDto(f.getId(), f.getSectionId(), f.getCode(), f.getLabelEn(), f.getLabelSi(), f.getLabelTa(), f.getFieldType(),
                PersonService.options(f), f.isRequired(), f.getCore(), PersonService.lines(f.getScanLabels()), f.getHelp(), f.getSortOrder(), f.isActive(),
                f.getShowIfField(), PersonService.lines(f.getShowIfValues()));
    }

    private static String code(String in) {
        String code = in == null ? "" : in.strip().toLowerCase();
        if (!code.matches(CODE)) throw new BusinessException("Enter a code that starts with a letter and has only small letters, digits and _, such as blood_group.");
        return code;
    }

    private static String text(String in, int max, String missing) {
        String t = opt(in, max);
        if (t == null) throw new BusinessException(missing);
        return t;
    }

    private static String opt(String in, int max) {
        if (in == null || in.isBlank()) return null;
        String t = in.strip();
        if (t.length() > max) throw new BusinessException("Use at most " + max + " characters.");
        return t;
    }
}
