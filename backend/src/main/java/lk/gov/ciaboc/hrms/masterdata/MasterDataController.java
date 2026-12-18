package lk.gov.ciaboc.hrms.masterdata;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Reference lists. Records are deactivated, never deleted, because history points at them. */
@RestController
@RequestMapping("/api/master")
public class MasterDataController {

    private record Kind<T extends RefEntity>(String label, JpaRepository<T, Long> repository, Supplier<T> factory) {}

    public record RefDto(Long id, String code, String nameEn, String nameSi, String nameTa, int sortOrder, boolean active,
            Integer rank, Boolean allowsNesting) {
        static RefDto of(RefEntity e) {
            OrgUnitType t = e instanceof OrgUnitType o ? o : null;
            return new RefDto(e.getId(), e.getCode(), e.getNameEn(), e.getNameSi(), e.getNameTa(), e.getSortOrder(), e.isActive(),
                    t == null ? null : t.getRank(), t == null ? null : t.isAllowsNesting());
        }
    }

    public record RefInput(
            @NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9_./-]+", message = "may only contain letters, digits and _ . / -") String code,
            @NotBlank @Size(max = 200) String nameEn, @Size(max = 200) String nameSi, @Size(max = 200) String nameTa,
            int sortOrder, boolean active, @Min(0) @Max(1000) Integer rank, Boolean allowsNesting) {}

    private final Map<String, Kind<?>> kinds;
    private final AuditService audit;

    public MasterDataController(LocationRepository locations, CostCentreRepository costCentres, GradeRepository grades,
            DesignationRepository designations, OrgUnitTypeRepository unitTypes, AuditService audit) {
        this.audit = audit;
        this.kinds = Map.of(
                "locations", new Kind<>("Location", locations, Location::new),
                "cost-centres", new Kind<>("Cost centre", costCentres, CostCentre::new),
                "grades", new Kind<>("Grade", grades, Grade::new),
                "designations", new Kind<>("Designation", designations, Designation::new),
                "unit-types", new Kind<>("Unit type", unitTypes, OrgUnitType::new));
    }

    @GetMapping("/{kind}")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    public List<RefDto> list(@PathVariable String kind) {
        return kind(kind).repository().findAll(Sort.by("sortOrder", "nameEn")).stream().map(RefDto::of).toList();
    }

    @PostMapping("/{kind}")
    @PreAuthorize("hasAuthority('MASTER_EDIT')")
    @Transactional
    public RefDto create(@PathVariable String kind, @Valid @RequestBody RefInput in) {
        return save(kind(kind), null, in);
    }

    @PutMapping("/{kind}/{id}")
    @PreAuthorize("hasAuthority('MASTER_EDIT')")
    @Transactional
    public RefDto update(@PathVariable String kind, @PathVariable Long id, @Valid @RequestBody RefInput in) {
        return save(kind(kind), id, in);
    }

    private <T extends RefEntity> RefDto save(Kind<T> kind, Long id, RefInput in) {
        T e = id == null ? kind.factory().get()
                : kind.repository().findById(id).orElseThrow(() -> new NotFoundException(kind.label(), id));
        RefDto before = id == null ? null : RefDto.of(e);
        e.setCode(in.code().trim().toUpperCase());
        e.setNameEn(in.nameEn().trim());
        e.setNameSi(blankToNull(in.nameSi()));
        e.setNameTa(blankToNull(in.nameTa()));
        e.setSortOrder(in.sortOrder());
        e.setActive(in.active());
        if (e instanceof OrgUnitType t) {
            if (in.rank() == null) throw new BusinessException("Enter the hierarchy rank of the unit type.");
            if (id != null && t.getRank() != in.rank()) {
                throw new BusinessException("The rank of an existing unit type cannot be changed, because existing units were placed using it.");
            }
            t.setRank(in.rank());
            t.setAllowsNesting(Boolean.TRUE.equals(in.allowsNesting()));
        }
        kind.repository().saveAndFlush(e);
        RefDto after = RefDto.of(e);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", before);
        details.put("after", after);
        audit.record(id == null ? "CREATE" : "UPDATE", kind.label(), e.getId(),
                (id == null ? "Created " : "Updated ") + kind.label().toLowerCase() + " " + e.getNameEn(), null, details);
        return after;
    }

    private Kind<?> kind(String name) {
        Kind<?> k = kinds.get(name);
        if (k == null) throw new NotFoundException("Reference list", name);
        return k;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
