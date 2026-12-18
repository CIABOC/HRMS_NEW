package lk.gov.ciaboc.hrms.organization;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.RequestStatus;
import lk.gov.ciaboc.hrms.establishment.*;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** The organization chart on any date, optionally with a draft laid over it, and the position categories. */
@RestController
@RequestMapping("/api/org")
@RequiredArgsConstructor
public class StructureController {

    private final StructureRecords records;
    private final StructureChangeSetRepository sets;
    private final StructureChangeItemRepository items;
    private final OrgUnitVersionRepository unitVersions;
    private final OrgUnitRepository orgUnits;
    private final PositionCategoryRepository categories;
    private final PositionCategoryVersionRepository categoryVersions;
    private final DesignationCategoryRepository designationCategories;
    private final DesignationRepository designations;
    private final PostOccupancyRepository occupancies;
    private final EmployeeRepository employees;
    private final AuditService audit;
    private final Clock clock;

    public record UnitDto(Long id, String code, String nameEn, String nameSi, String nameTa, Long typeId, Long parentId, Long locationId,
            Long costCentreId, boolean active, String change, int sortOrder) {}

    public record CategoryDto(Long id, String code, String nameEn, String nameSi, String nameTa, Long parentId, boolean closed, boolean changed) {}

    public record DesignationDto(Long id, String code, String nameEn, String nameSi, String nameTa, boolean active, Long categoryId, boolean changed) {}

    public record Holder(Long occupancyId, Long employeeId, String employeeNo, String name, MovementType movement, Basis basis,
            LocalDate from, LocalDate lastDay) {}

    public record PostDto(Long id, String postNo, Long designationId, Long gradeId, Long unitId, Long reportsToId, PostStatus status,
            Coverage coverage, List<Holder> holders, String change) {}

    public record Snapshot(LocalDate asOf, List<UnitDto> units, List<CategoryDto> categories, List<DesignationDto> designations, List<PostDto> posts) {}

    @GetMapping("/snapshot")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public Snapshot snapshot(@RequestParam(required = false) LocalDate asOf, @RequestParam(required = false) Long changeSetId) {
        LocalDate date = asOf == null ? LocalDate.now(clock) : asOf;
        List<StructureChangeItem> overlay = List.of();
        if (changeSetId != null) {
            StructureChangeSet set = sets.findById(changeSetId).orElseThrow(() -> new NotFoundException("Structure change", changeSetId));
            date = set.getEffectiveDate();
            if (set.getStatus() != RequestStatus.APPROVED) overlay = items.findByChangeSetIdOrderById(changeSetId);
        }
        StructureState s = records.on(date);
        s.overlay(overlay);

        Map<Long, List<PostOccupancy>> byPost = occupancies.findInForce(date).stream().collect(Collectors.groupingBy(PostOccupancy::getPostId));
        Map<Long, Employee> people = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, e -> e));
        Map<Long, Integer> order = orgUnits.findAll().stream().collect(Collectors.toMap(OrgUnit::getId, OrgUnit::getSortOrder));
        return new Snapshot(date,
                s.getUnits().values().stream().filter(u -> u.isActive() || u.getChange() != null).map(u -> {
                    UnitData d = u.getData();
                    return new UnitDto(u.getId(), d.code(), d.nameEn(), d.nameSi(), d.nameTa(), d.typeId(), d.parentId(), d.locationId(),
                            d.costCentreId(), u.isActive(), u.getChange(), order.getOrDefault(u.getId(), 1000));
                }).toList(),
                categories.findAll(Sort.by("id")).stream().filter(c -> s.getCategoryParents().containsKey(c.getId()))
                        .map(c -> new CategoryDto(c.getId(), c.getCode(), c.getNameEn(), c.getNameSi(), c.getNameTa(),
                                s.getCategoryParents().get(c.getId()), c.isClosed(), s.getChangedCategories().contains(c.getId()))).toList(),
                designations.findAll(Sort.by("sortOrder", "nameEn")).stream().map(d -> designation(d, s)).toList(),
                s.getPosts().values().stream().filter(p -> p.getStatus() != PostStatus.ABOLISHED).map(p -> {
                    List<PostOccupancy> held = byPost.getOrDefault(p.getId(), List.of());
                    return new PostDto(p.getId(), p.getPostNo(), p.getDesignationId(), p.getGradeId(), p.getUnitId(), p.getReportsToId(),
                            p.getStatus(), Coverage.of(p.getStatus(), held), held.stream().sorted(Comparator.comparing(PostOccupancy::getBasis))
                                    .map(o -> holder(o, people.get(o.getEmployeeId()))).toList(), p.getChange());
                }).toList());
    }

    private static DesignationDto designation(Designation d, StructureState s) {
        return new DesignationDto(d.getId(), d.getCode(), d.getNameEn(), d.getNameSi(), d.getNameTa(), d.isActive(),
                s.getDesignationCategories().get(d.getId()), s.getChangedDesignations().contains(d.getId()));
    }

    static Holder holder(PostOccupancy o, Employee e) {
        return new Holder(o.getId(), e.getId(), e.getEmployeeNo(), e.getNameWithInitials(), o.getMovement(), o.getBasis(), o.getEffectiveFrom(), o.lastDay());
    }

    // ---- history -------------------------------------------------------------------------------------------------

    public record UnitHistory(LocalDate from, LocalDate lastDay, boolean replacedSameDay, String nameEn, Long typeId, Long parentId,
            Long locationId, Long costCentreId, UnitStatus status, String changeNo, String recordedBy, Instant recordedAt) {}

    @GetMapping("/units/{id}/history")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public List<UnitHistory> unitHistory(@PathVariable Long id) {
        Map<Long, String> numbers = changeNumbers();
        return unitVersions.findByUnitIdOrderByIdDesc(id).stream().map(v -> new UnitHistory(v.getEffectiveFrom(), v.lastDay(), v.superseded(),
                v.getNameEn(), v.getTypeId(), v.getParentId(), v.getLocationId(), v.getCostCentreId(), v.getStatus(),
                numbers.get(v.getChangeSetId()), v.getCreatedBy(), v.getCreatedAt())).toList();
    }

    public record CategoryHistory(LocalDate from, LocalDate lastDay, boolean replacedSameDay, Long categoryId, String changeNo, String recordedBy) {}

    @GetMapping("/designations/{id}/history")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public List<CategoryHistory> designationHistory(@PathVariable Long id) {
        Map<Long, String> numbers = changeNumbers();
        return designationCategories.findByDesignationIdOrderByIdDesc(id).stream().map(v -> new CategoryHistory(v.getEffectiveFrom(),
                v.lastDay(), v.superseded(), v.getCategoryId(), numbers.get(v.getChangeSetId()), v.getCreatedBy())).toList();
    }

    private Map<Long, String> changeNumbers() {
        Map<Long, String> m = new HashMap<>();
        sets.findAll().forEach(s -> m.put(s.getId(), s.getChangeNo()));
        return m;
    }

    // ---- position categories ------------------------------------------------------------------------------------

    public record CategoryInput(@NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9_./-]+", message = "may only contain letters, digits and _ . / -") String code,
            @NotBlank @Size(max = 200) String nameEn, @Size(max = 200) String nameSi, @Size(max = 200) String nameTa,
            Long parentId, LocalDate effectiveFrom, boolean closed) {}

    @PostMapping("/categories")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    @Transactional
    public void createCategory(@Valid @RequestBody CategoryInput in) {
        LocalDate from = in.effectiveFrom() == null ? LocalDate.now(clock) : in.effectiveFrom();
        if (categories.existsByCodeIgnoreCase(in.code().trim())) throw new BusinessException("The category code " + in.code() + " is already in use.");
        if (in.parentId() != null) {
            PositionCategory parent = category(in.parentId());
            if (parent.isClosed() || !records.on(from).getCategoryParents().containsKey(parent.getId())) {
                throw new BusinessException(parent.getNameEn() + " is closed or does not exist on that date, so nothing can be placed in it.");
            }
        }
        PositionCategory c = new PositionCategory();
        c.setCode(in.code().trim().toUpperCase());
        c.setCreatedBy(CurrentUser.name());
        names(c, in);
        categories.save(c);
        PositionCategoryVersion v = new PositionCategoryVersion();
        v.setCategoryId(c.getId());
        v.setParentId(in.parentId());
        v.setEffectiveFrom(from);
        v.setCreatedBy(CurrentUser.name());
        categoryVersions.save(v);
        audit.record("CREATE", "CATEGORY", c.getId(), "Created position category " + c.getNameEn());
    }

    /** Renames, closes or reopens a category. Nesting is changed through a structure draft. */
    @PutMapping("/categories/{id}")
    @PreAuthorize("hasAuthority('ORG_EDIT')")
    @Transactional
    public void updateCategory(@PathVariable Long id, @Valid @RequestBody CategoryInput in) {
        PositionCategory c = category(id);
        if (in.closed() && !c.isClosed()) {
            LocalDate today = LocalDate.now(clock);
            boolean used = designationCategories.findReaching(today).stream().anyMatch(v -> id.equals(v.getCategoryId()));
            boolean parent = categoryVersions.findReaching(today).stream()
                    .anyMatch(v -> id.equals(v.getParentId()) && !category(v.getCategoryId()).isClosed());
            if (used || parent) throw new BusinessException("Move the designations and sub-categories out of " + c.getNameEn() + " before closing it.");
        }
        String before = c.getNameEn() + (c.isClosed() ? " (closed)" : "");
        names(c, in);
        c.setClosed(in.closed());
        audit.record("UPDATE", "CATEGORY", id, "Updated position category " + c.getNameEn(), null,
                Map.of("before", before, "after", c.getNameEn() + (c.isClosed() ? " (closed)" : "")));
    }

    private PositionCategory category(Long id) {
        return categories.findById(id).orElseThrow(() -> new NotFoundException("Category", id));
    }

    private static void names(PositionCategory c, CategoryInput in) {
        c.setNameEn(in.nameEn().trim());
        c.setNameSi(in.nameSi() == null || in.nameSi().isBlank() ? null : in.nameSi().trim());
        c.setNameTa(in.nameTa() == null || in.nameTa().isBlank() ? null : in.nameTa().trim());
    }
}
