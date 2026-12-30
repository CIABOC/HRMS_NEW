package lk.gov.ciaboc.hrms.establishment;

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
import lk.gov.ciaboc.hrms.common.OutOfScopeException;
import lk.gov.ciaboc.hrms.security.AccessScope;
import lk.gov.ciaboc.hrms.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class EstablishmentController {

    private final EstablishmentService service;
    private final PostRepository posts;
    private final PostVersionRepository postVersions;
    private final PostOccupancyRepository occupancies;
    private final EmployeeRepository employees;
    private final lk.gov.ciaboc.hrms.person.PersonService people;
    private final AuditService audit;
    private final Clock clock;
    private final AccessScope scope;

    // ---- posts ---------------------------------------------------------------------------------------------------

    public record PostVersionDto(LocalDate from, LocalDate lastDay, boolean replacedSameDay, Long unitId, Long reportsToId, String reportsTo,
            PostStatus status, String source, String recordedBy, Instant recordedAt) {}

    public record OccupancyDto(Long id, Long postId, String postNo, Long employeeId, String employeeNo, String employeeName, MovementType movement,
            Basis basis, LocalDate from, LocalDate lastDay, EndReason endReason, String authority, String referenceNo, String remarks,
            String exceptionReason, String recordedBy, boolean current, boolean canEnd) {}

    public record PostDetail(Long id, String postNo, Long designationId, Long gradeId, List<PostVersionDto> versions, List<OccupancyDto> occupancies) {}

    @GetMapping("/posts/{id}")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public PostDetail post(@PathVariable Long id) {
        Post p = posts.findById(id).orElseThrow(() -> new NotFoundException("Post", id));
        Map<Long, String> postNos = postNos();
        return new PostDetail(p.getId(), p.getPostNo(), p.getDesignationId(), p.getGradeId(),
                postVersions.findByPostIdOrderByIdDesc(id).stream().map(v -> new PostVersionDto(v.getEffectiveFrom(), v.lastDay(), v.superseded(),
                        v.getUnitId(), v.getReportsToId(), postNos.get(v.getReportsToId()), v.getStatus(), v.getSource(), v.getCreatedBy(),
                        v.getCreatedAt())).toList(),
                dtos(occupancies.findByPostIdOrderByEffectiveFromDescIdDesc(id), postNos));
    }

    private Map<Long, String> postNos() {
        return posts.findAll().stream().collect(Collectors.toMap(Post::getId, Post::getPostNo));
    }

    private List<OccupancyDto> dtos(List<PostOccupancy> list, Map<Long, String> postNos) {
        LocalDate today = LocalDate.now(clock);
        Map<Long, Employee> people = employees.findAllById(list.stream().map(PostOccupancy::getEmployeeId).toList()).stream()
                .collect(Collectors.toMap(Employee::getId, e -> e));
        return list.stream().map(o -> {
            Employee e = people.get(o.getEmployeeId());
            return new OccupancyDto(o.getId(), o.getPostId(), postNos.get(o.getPostId()), e.getId(), e.getEmployeeNo(), e.getNameWithInitials(),
                    o.getMovement(), o.getBasis(), o.getEffectiveFrom(), o.lastDay(), o.getEndReason(), o.getAuthority(), o.getReferenceNo(),
                    o.getRemarks(), o.getExceptionReason(), o.getCreatedBy(), o.inForceOn(today), o.getEndReason() == null && o.reaches(today));
        }).toList();
    }

    public record MovementInput(@NotNull Long employeeId, @NotNull MovementType type, @NotNull LocalDate effectiveFrom, LocalDate lastDay,
            @NotBlank @Size(max = 200) String authority, @Size(max = 120) String referenceNo, @Size(max = 2000) String remarks,
            @Size(max = 2000) String exceptionReason) {}

    @PostMapping("/posts/{id}/occupancies")
    @PreAuthorize("hasAuthority('ESTABLISHMENT_EDIT')")
    public void recordMovement(@PathVariable Long id, @Valid @RequestBody MovementInput in) {
        service.record(id, new EstablishmentService.Movement(in.employeeId(), in.type(), in.effectiveFrom(), in.lastDay(), in.authority(),
                in.referenceNo(), in.remarks(), in.exceptionReason()));
    }

    public record EndInput(@NotNull LocalDate lastDay, @NotNull EndReason reason, @Size(max = 2000) String remarks) {}

    @PostMapping("/occupancies/{id}/end")
    @PreAuthorize("hasAuthority('ESTABLISHMENT_EDIT')")
    public void end(@PathVariable Long id, @Valid @RequestBody EndInput in) {
        service.end(id, in.lastDay(), in.reason(), in.remarks());
    }

    // ---- employees (minimal register) -----------------------------------------------------------------------------

    public record EmployeeDto(Long id, String employeeNo, String fullName, String nameWithInitials, boolean active, String currentPostNo, Long personId) {}

    public record EmployeeInput(@NotBlank @Size(max = 30) String employeeNo, @NotBlank @Size(max = 250) String fullName,
            @NotBlank @Size(max = 200) String nameWithInitials, boolean active) {}

    @GetMapping("/employees")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public List<EmployeeDto> employees() {
        Map<Long, String> postNos = postNos();
        Map<Long, String> held = new HashMap<>();
        occupancies.findInForce(LocalDate.now(clock)).stream().filter(o -> o.getBasis() == Basis.PERMANENT)
                .forEach(o -> held.put(o.getEmployeeId(), postNos.get(o.getPostId())));
        return employees.findAll(Sort.by("employeeNo")).stream().filter(e -> visible(Permission.ORG_VIEW, e)).map(e -> new EmployeeDto(e.getId(), e.getEmployeeNo(), e.getFullName(),
                e.getNameWithInitials(), e.isActive(), held.get(e.getId()), e.getPersonId())).toList();
    }

    @GetMapping("/employees/{id}/postings")
    @PreAuthorize("hasAuthority('ORG_VIEW')")
    @Transactional(readOnly = true)
    public List<OccupancyDto> postings(@PathVariable Long id) {
        requireVisible(Permission.ORG_VIEW, employees.findById(id).orElseThrow(() -> new NotFoundException("Employee", id)));
        return dtos(occupancies.findByEmployeeIdOrderByEffectiveFromDescIdDesc(id), postNos());
    }

    @PostMapping("/employees")
    @PreAuthorize("hasAuthority('ESTABLISHMENT_EDIT')")
    @Transactional
    public void createEmployee(@Valid @RequestBody EmployeeInput in) {
        scope.requireEverywhere(Permission.ESTABLISHMENT_EDIT, "register an employee who is not yet posted to a unit");
        if (employees.existsByEmployeeNoIgnoreCase(in.employeeNo().trim())) {
            throw new BusinessException("Employee number " + in.employeeNo().trim() + " is already in use.");
        }
        Employee e = new Employee();
        e.setPersonId(people.newPerson(in.fullName().trim(), in.nameWithInitials().trim()).getId());
        saveEmployee(e, in, "CREATE", "Registered employee ");
    }

    @PutMapping("/employees/{id}")
    @PreAuthorize("hasAuthority('ESTABLISHMENT_EDIT')")
    @Transactional
    public void updateEmployee(@PathVariable Long id, @Valid @RequestBody EmployeeInput in) {
        Employee e = employees.findById(id).orElseThrow(() -> new NotFoundException("Employee", id));
        requireVisible(Permission.ESTABLISHMENT_EDIT, e);
        if (!in.active() && e.isActive() && !occupancies.findPermanentReaching(id, LocalDate.now(clock)).isEmpty()) {
            throw new BusinessException(e.getNameWithInitials() + " still holds a post. Record the end of that posting first.");
        }
        saveEmployee(e, in, "UPDATE", "Updated employee ");
    }

    /**
     * Whether the user may see or change an employee: everyone, for a permission held for the whole Commission;
     * otherwise employees who hold or cover a post in the user's units today. With ORG_VIEW, active employees who are
     * not posted anywhere are listed too, so that they can be chosen for an appointment.
     */
    private boolean visible(Permission p, Employee e) {
        Set<Long> units = scope.units(p);
        if (units == null) return true;
        Set<Long> unitsOfEmployee = scope.unitsOfEmployees().getOrDefault(e.getId(), Set.of());
        if (unitsOfEmployee.isEmpty()) return p == Permission.ORG_VIEW && e.isActive();
        return unitsOfEmployee.stream().anyMatch(units::contains);
    }

    private void requireVisible(Permission p, Employee e) {
        if (!visible(p, e)) throw new OutOfScopeException(e.getNameWithInitials() + " works outside the organizational units you are responsible for.");
    }

    private void saveEmployee(Employee e, EmployeeInput in, String action, String verb) {
        e.setEmployeeNo(in.employeeNo().trim().toUpperCase());
        e.setFullName(in.fullName().trim());
        e.setNameWithInitials(in.nameWithInitials().trim());
        e.setActive(in.active());
        employees.saveAndFlush(e);
        audit.record(action, "Employee", e.getId(), verb + e.getEmployeeNo(), null, Map.of("name", e.getFullName(), "active", e.isActive()));
    }
}
