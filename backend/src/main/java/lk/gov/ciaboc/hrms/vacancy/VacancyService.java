package lk.gov.ciaboc.hrms.vacancy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.OfficialRecordLock;
import lk.gov.ciaboc.hrms.common.RequestNumbers;
import lk.gov.ciaboc.hrms.establishment.Basis;
import lk.gov.ciaboc.hrms.establishment.Employee;
import lk.gov.ciaboc.hrms.establishment.EmployeeRepository;
import lk.gov.ciaboc.hrms.establishment.EndReason;
import lk.gov.ciaboc.hrms.establishment.PostOccupancy;
import lk.gov.ciaboc.hrms.establishment.PostOccupancyRepository;
import lk.gov.ciaboc.hrms.establishment.PostStatus;
import lk.gov.ciaboc.hrms.establishment.PostVersion;
import lk.gov.ciaboc.hrms.establishment.PostVersionRepository;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.masterdata.Grade;
import lk.gov.ciaboc.hrms.masterdata.GradeRepository;
import lk.gov.ciaboc.hrms.organization.StructureRecords;
import lk.gov.ciaboc.hrms.organization.StructureState;
import lk.gov.ciaboc.hrms.person.Person;
import lk.gov.ciaboc.hrms.person.PersonRepository;
import lk.gov.ciaboc.hrms.recruitment.JobApplication;
import lk.gov.ciaboc.hrms.recruitment.JobApplicationRepository;
import lk.gov.ciaboc.hrms.recruitment.SchemeOfRecruitment;
import lk.gov.ciaboc.hrms.recruitment.SchemeOfRecruitmentRepository;
import lk.gov.ciaboc.hrms.recruitment.VacancyAdvert;
import lk.gov.ciaboc.hrms.recruitment.VacancyAdvertRepository;
import lk.gov.ciaboc.hrms.security.AppRoleRepository;
import lk.gov.ciaboc.hrms.security.AppUser;
import lk.gov.ciaboc.hrms.security.AppUserRepository;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lk.gov.ciaboc.hrms.security.Permission;
import lk.gov.ciaboc.hrms.workflow.Notification;
import lk.gov.ciaboc.hrms.workflow.NotificationRepository;
import lk.gov.ciaboc.hrms.workflow.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The vacancy register (requirements 5.1 to 5.7). {@link #sync()} compares the official postings with the register:
 * it creates a vacancy when a post becomes unfilled or is about to (a recorded leaving date, a retirement worked out
 * from the date of birth, a fixed-term posting, a new post), keeps its date and status current, marks it filled when a
 * permanent holder is appointed, and raises alerts at the configured lead times.
 */
@Service
@RequiredArgsConstructor
public class VacancyService {

    static final String ENTITY = "Vacancy";
    static final String SYSTEM = "system";
    /** A post that has been vacant for longer than this when first seen is registered without an alert: alerts are early warnings. */
    static final int LATE_ALERT_DAYS = 7;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final List<Vacancy.Status> FINAL = List.of(Vacancy.Status.FILLED, Vacancy.Status.CANCELLED);
    private static final Set<VacancyAdvert.Status> HOLDING = EnumSet.of(VacancyAdvert.Status.SUBMITTED, VacancyAdvert.Status.APPROVED,
            VacancyAdvert.Status.PUBLISHED);
    private static final Set<VacancyAdvert.Status> STILL_LINKED = EnumSet.of(VacancyAdvert.Status.SUBMITTED, VacancyAdvert.Status.APPROVED,
            VacancyAdvert.Status.PUBLISHED, VacancyAdvert.Status.CLOSED);

    private final VacancyRepository vacancies;
    private final VacancySettingRepository settings;
    private final AlertRecipientRepository recipients;
    private final VacancyAlertRepository alerts;
    private final AlertDeliveryRepository deliveries;
    private final AlertMailer mailer;
    private final StructureRecords structure;
    private final PostOccupancyRepository occupancies;
    private final PostVersionRepository postVersions;
    private final EmployeeRepository employees;
    private final PersonRepository persons;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final VacancyAdvertRepository adverts;
    private final JobApplicationRepository applications;
    private final SchemeOfRecruitmentRepository schemes;
    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final NotificationService notifications;
    private final NotificationRepository notificationRecords;
    private final OfficialRecordLock lock;
    private final RequestNumbers numbers;
    private final AuditService audit;
    private final Clock clock;

    // ---- keeping the register current ------------------------------------------------------------------------------------

    public record SyncResult(int created, int changed, int filled, int cancelled, int alerts) {}

    /** What the postings say about one post: when it becomes unfilled, why, and whether a successor is already recorded. */
    private record Expected(Vacancy.Cause cause, LocalDate date, boolean projected, PostOccupancy leaving, boolean stillHeld,
            PostOccupancy successor) {}

    /** Everything the descriptions need, loaded once per run. */
    private record Context(LocalDate today, StructureState state, Map<Long, Employee> employees, Map<Long, String> designations,
            Map<Long, String> grades, VacancySetting setting) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SyncResult sync() {
        lock.hold(); // the postings must not change while they are read
        LocalDate today = LocalDate.now(clock);
        VacancySetting setting = setting();
        StructureState state = structure.on(today);
        Map<Long, List<PostOccupancy>> permanent = occupancies.findAll().stream()
                .filter(o -> o.getBasis() == Basis.PERMANENT && (o.getEffectiveTo() == null || o.getEffectiveTo().isAfter(o.getEffectiveFrom())))
                .sorted(Comparator.comparing(PostOccupancy::getEffectiveFrom))
                .collect(Collectors.groupingBy(PostOccupancy::getPostId));
        Map<Long, Employee> staff = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, Function.identity()));
        Map<Long, LocalDate> born = births(staff.values());
        Map<Long, PostVersion> first = new HashMap<>();
        for (PostVersion v : postVersions.findAll()) first.merge(v.getPostId(), v, (a, b) -> a.getEffectiveFrom().isAfter(b.getEffectiveFrom()) ? b : a);
        Map<Long, VacancyAdvert> holding = new HashMap<>();
        for (VacancyAdvert a : adverts.findAll()) {
            if (!HOLDING.contains(a.getStatus())) continue;
            for (Long pid : a.getPostIds()) holding.merge(pid, a, (x, y) -> x.getId() > y.getId() ? x : y);
        }
        Context ctx = new Context(today, state, staff, designationNames(), gradeNames(), setting);
        Map<Long, Vacancy> live = vacancies.findByStatusNotIn(FINAL).stream().collect(Collectors.toMap(Vacancy::getPostId, Function.identity()));

        int created = 0, changed = 0, filled = 0, cancelled = 0;
        for (StructureState.PostNode p : state.getPosts().values()) {
            if (p.getStatus() == PostStatus.ABOLISHED) continue;
            List<PostOccupancy> perms = permanent.getOrDefault(p.getId(), List.of());
            Expected e = expected(p, perms, born, first.get(p.getId()), setting, today);
            Vacancy v = live.remove(p.getId());

            // A vacancy about an earlier holder has ended: filled by a later permanent posting, or no longer expected.
            if (v != null && (e == null || !Objects.equals(v.getOccupancyId(), e.leaving() == null ? null : e.leaving().getId()))) {
                PostOccupancy filler = filler(v, perms);
                if (filler != null) {
                    fill(v, filler, ctx);
                    filled++;
                } else {
                    cancel(v, "No longer expected: the posting it depended on was changed.", ctx);
                    cancelled++;
                }
                v = null;
            }
            if (e == null) continue;
            if (e.successor() != null) {
                if (v != null) {
                    fill(v, e.successor(), ctx);
                    filled++;
                }
                continue; // a successor is already recorded: there is nothing to fill
            }
            if (v == null) {
                if (p.getStatus() == PostStatus.FROZEN) continue; // a frozen post is not to be filled
                v = new Vacancy();
                v.setVacancyNo(numbers.next("VCY"));
                v.setPostId(p.getId());
                v.setCreatedAt(Instant.now(clock));
                apply(v, p, e, holding, ctx);
                vacancies.save(v);
                audit.recordAs(SYSTEM, "VACANCY_CREATE", ENTITY, v.getId(), v.getVacancyNo() + ": " + describe(v, ctx), null, null);
                created++;
            } else {
                Vacancy.Status before = v.getStatus();
                LocalDate dateBefore = v.getExpectedDate();
                apply(v, p, e, holding, ctx);
                if (before != v.getStatus() || !dateBefore.equals(v.getExpectedDate())) {
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("statusBefore", before.name());
                    d.put("status", v.getStatus().name());
                    d.put("dateBefore", dateBefore.toString());
                    d.put("date", v.getExpectedDate().toString());
                    audit.recordAs(SYSTEM, "VACANCY_UPDATE", ENTITY, v.getId(), v.getVacancyNo() + " is now " + v.getStatus().name().toLowerCase()
                            + ", expected " + show(v.getExpectedDate()), null, d);
                    if (!v.getStatus().alerting()) deliveries.cancelPending(v.getId(), "The vacancy is now " + v.getStatus().name().toLowerCase() + ".");
                    changed++;
                }
            }
        }
        for (Vacancy v : live.values()) { // posts abolished or gone from the structure
            cancel(v, "The post was abolished.", ctx);
            cancelled++;
        }
        vacancies.flush();
        int raised = raiseAlerts(ctx);
        return new SyncResult(created, changed, filled, cancelled, raised);
    }

    private Expected expected(StructureState.PostNode p, List<PostOccupancy> perms, Map<Long, LocalDate> born, PostVersion first,
            VacancySetting setting, LocalDate today) {
        PostOccupancy current = perms.stream()
                .filter(o -> !o.getEffectiveFrom().isAfter(today) && (o.getEffectiveTo() == null || o.getEffectiveTo().isAfter(today)))
                .findFirst().orElse(null);
        PostOccupancy leaving;
        LocalDate date;
        Vacancy.Cause cause;
        boolean projected = false;
        if (current != null) {
            leaving = current;
            if (current.getEffectiveTo() != null) {
                date = current.getEffectiveTo();
                cause = cause(current.getEndReason());
            } else {
                LocalDate birth = born.get(current.getEmployeeId());
                if (birth == null) return null; // no date of birth: no retirement date to forecast
                date = birth.plusYears(setting.getRetirementAge());
                cause = Vacancy.Cause.RETIREMENT;
                projected = true;
            }
            if (date.isAfter(today.plusDays(setting.getHorizonDays()))) return null;
        } else {
            PostOccupancy last = perms.stream().filter(o -> o.getEffectiveTo() != null && !o.getEffectiveTo().isAfter(today))
                    .max(Comparator.comparing(PostOccupancy::getEffectiveTo)).orElse(null);
            if (last != null) {
                leaving = last;
                date = last.getEffectiveTo();
                cause = cause(last.getEndReason());
            } else {
                leaving = null;
                date = first == null ? today : first.getEffectiveFrom();
                cause = first != null && first.getSource() != null && first.getSource().startsWith("CCR-") ? Vacancy.Cause.CADRE_INCREASE
                        : Vacancy.Cause.NEW_POST;
            }
        }
        LocalDate after = leaving == null ? LocalDate.MIN : leaving.getEffectiveFrom();
        PostOccupancy successor = perms.stream().filter(o -> o.getEffectiveFrom().isAfter(after)).findFirst().orElse(null);
        return new Expected(cause, date, projected, leaving, current != null, successor);
    }

    private static Vacancy.Cause cause(EndReason reason) {
        if (reason == null) return Vacancy.Cause.END_OF_SERVICE_PERIOD; // a posting recorded with its last day
        return switch (reason) {
            case RETIREMENT -> Vacancy.Cause.RETIREMENT;
            case RESIGNATION -> Vacancy.Cause.RESIGNATION;
            case END_OF_CONTRACT -> Vacancy.Cause.END_OF_CONTRACT;
            case END_OF_SECONDMENT -> Vacancy.Cause.END_OF_SECONDMENT;
            case TERMINATION -> Vacancy.Cause.TERMINATION;
            case DEATH -> Vacancy.Cause.DEATH;
            case TRANSFER -> Vacancy.Cause.TRANSFER;
            case PROMOTION -> Vacancy.Cause.PROMOTION;
            case END_OF_COVER, OTHER -> Vacancy.Cause.OTHER;
        };
    }

    /** The permanent posting that filled an earlier vacancy: the first one that starts after the posting that ended. */
    private PostOccupancy filler(Vacancy v, List<PostOccupancy> perms) {
        LocalDate after = v.getOccupancyId() == null ? LocalDate.MIN
                : perms.stream().filter(o -> o.getId().equals(v.getOccupancyId())).map(PostOccupancy::getEffectiveFrom).findFirst().orElse(LocalDate.MIN);
        return perms.stream().filter(o -> !o.getId().equals(v.getOccupancyId()) && o.getEffectiveFrom().isAfter(after)).findFirst().orElse(null);
    }

    private void apply(Vacancy v, StructureState.PostNode p, Expected e, Map<Long, VacancyAdvert> holding, Context ctx) {
        v.setCause(e.cause());
        v.setExpectedDate(e.date());
        v.setProjected(e.projected());
        v.setOccupancyId(e.leaving() == null ? null : e.leaving().getId());
        v.setLeavingEmployeeId(e.leaving() == null ? null : e.leaving().getEmployeeId());
        VacancyAdvert linked = v.getAdvertId() == null ? null : adverts.findById(v.getAdvertId()).filter(a -> STILL_LINKED.contains(a.getStatus())).orElse(null);
        if (linked == null) linked = holding.get(p.getId());
        v.setAdvertId(linked == null ? null : linked.getId());
        boolean advertised = linked != null && (linked.getStatus() == VacancyAdvert.Status.PUBLISHED || linked.getStatus() == VacancyAdvert.Status.CLOSED);
        Vacancy.Status status;
        if (p.getStatus() == PostStatus.FROZEN) status = Vacancy.Status.FROZEN;
        else if (advertised) status = Vacancy.Status.ADVERTISED;
        else if (e.stillHeld()) status = Vacancy.Status.FORECAST;
        else status = Vacancy.Status.OPEN;
        if (status != v.getStatus() || v.getId() == null) v.setUpdatedAt(Instant.now(clock));
        v.setStatus(status);
    }

    /** Filled: the post's own status follows from the posting; nothing more is sent about it (requirement 5.7). */
    private void fill(Vacancy v, PostOccupancy by, Context ctx) {
        v.setStatus(Vacancy.Status.FILLED);
        v.setFilledOn(by.getEffectiveFrom());
        v.setFilledOccupancyId(by.getId());
        v.setUpdatedAt(Instant.now(clock));
        int stopped = deliveries.cancelPending(v.getId(), "The vacancy was filled.");
        Employee who = ctx.employees().get(by.getEmployeeId());
        audit.recordAs(SYSTEM, "VACANCY_FILLED", ENTITY, v.getId(), v.getVacancyNo() + " filled by " + (who == null ? "a permanent posting"
                : who.getNameWithInitials()) + " from " + show(by.getEffectiveFrom()), null, stopped == 0 ? null : Map.of("emailsStopped", stopped));
    }

    private void cancel(Vacancy v, String reason, Context ctx) {
        v.setStatus(Vacancy.Status.CANCELLED);
        v.setClosedReason(reason);
        v.setUpdatedAt(Instant.now(clock));
        deliveries.cancelPending(v.getId(), reason);
        audit.recordAs(SYSTEM, "VACANCY_CANCEL", ENTITY, v.getId(), v.getVacancyNo() + " cancelled", reason, null);
    }

    // ---- alerts ----------------------------------------------------------------------------------------------------------

    /**
     * Raises, for each vacancy nothing has been done about yet, the most urgent lead time it has reached, once per vacancy
     * date. A vacancy first seen well after its date is registered without an alert.
     */
    private int raiseAlerts(Context ctx) {
        List<Integer> leads = new ArrayList<>(ctx.setting().leads());
        if (!leads.contains(0)) leads.add(0);
        leads.sort(Comparator.naturalOrder());
        List<AppUser> to = null;
        int raised = 0;
        for (Vacancy v : vacancies.findByStatusNotIn(FINAL)) {
            if (!v.getStatus().alerting()) continue;
            long days = ChronoUnit.DAYS.between(ctx.today(), v.getExpectedDate());
            if (days < -LATE_ALERT_DAYS) continue;
            Integer lead = leads.stream().filter(l -> days <= l).findFirst().orElse(null);
            if (lead == null) continue;
            if (alerts.existsByVacancyIdAndExpectedDateAndLeadDaysLessThanEqual(v.getId(), v.getExpectedDate(), lead)) continue;
            if (to == null) to = recipientsNow(ctx.today());
            raise(v, lead, days, to, ctx);
            raised++;
        }
        return raised;
    }

    private void raise(Vacancy v, int lead, long days, List<AppUser> to, Context ctx) {
        VacancyAlert a = new VacancyAlert();
        a.setVacancyId(v.getId());
        a.setLeadDays(lead);
        a.setExpectedDate(v.getExpectedDate());
        a.setTitle(clip(alertTitle(v, days, ctx), 300));
        a.setRaisedAt(Instant.now(clock));
        alerts.save(a);
        boolean email = ctx.setting().isEmailEnabled();
        boolean server = mailer.configured();
        for (AppUser u : to) {
            AlertDelivery inApp = delivery(a, u, AlertDelivery.Channel.IN_APP);
            inApp.setNotificationId(notifications.sendOne(u.getUsername(), a.getTitle(), "/vacancies/" + v.getId()));
            inApp.setStatus(AlertDelivery.Status.SENT);
            inApp.setAttempts(1);
            inApp.setSentAt(Instant.now(clock));
            deliveries.save(inApp);

            AlertDelivery mail = delivery(a, u, AlertDelivery.Channel.EMAIL);
            mail.setAddress(u.getEmail());
            if (!email) {
                mail.setStatus(AlertDelivery.Status.NOT_CONFIGURED);
                mail.setLastError("Email alerts are turned off in the vacancy alert settings.");
            } else if (!server) {
                mail.setStatus(AlertDelivery.Status.NOT_CONFIGURED);
                mail.setLastError("No mail server is set up for the HRMS.");
            } else if (u.getEmail() == null || u.getEmail().isBlank()) {
                mail.setStatus(AlertDelivery.Status.NO_ADDRESS);
                mail.setLastError("The user has no official email address.");
            } else {
                mail.setStatus(AlertDelivery.Status.PENDING);
            }
            deliveries.save(mail);
        }
        audit.recordAs(SYSTEM, "VACANCY_ALERT", ENTITY, v.getId(), a.getTitle(), null,
                Map.of("leadDays", lead, "recipients", to.stream().map(AppUser::getUsername).toList()));
    }

    private static AlertDelivery delivery(VacancyAlert a, AppUser u, AlertDelivery.Channel channel) {
        AlertDelivery d = new AlertDelivery();
        d.setAlertId(a.getId());
        d.setUsername(u.getUsername());
        d.setChannel(channel);
        return d;
    }

    private String alertTitle(Vacancy v, long days, Context ctx) {
        String post = postLabel(v.getPostId(), ctx);
        String why = causeText(v, ctx);
        if (days > 0) {
            return "Post " + post + (v.isProjected() ? " is expected to become vacant on " : " becomes vacant on ") + show(v.getExpectedDate())
                    + ", in " + days + (days == 1 ? " day" : " days") + ": " + why;
        }
        if (v.getStatus() == Vacancy.Status.FORECAST) {
            return "Post " + post + " was due to become vacant on " + show(v.getExpectedDate()) + " and is still held: " + why;
        }
        return "Post " + post + " is vacant from " + show(v.getExpectedDate()) + ": " + why;
    }

    /** Active users holding a recipient role, and the named users, each once. */
    List<AppUser> recipientsNow(LocalDate today) {
        List<AlertRecipient> list = recipients.findAll();
        Set<String> roleCodes = list.stream().filter(r -> r.getKind() == AlertRecipient.Kind.ROLE).map(r -> r.getValue().toUpperCase())
                .collect(Collectors.toSet());
        Set<String> named = list.stream().filter(r -> r.getKind() == AlertRecipient.Kind.USER).map(r -> r.getValue().toLowerCase())
                .collect(Collectors.toSet());
        return users.findAll().stream().filter(AppUser::isActive)
                .filter(u -> named.contains(u.getUsername().toLowerCase())
                        || u.current(today).stream().anyMatch(a -> roleCodes.contains(a.getRole().getCode().toUpperCase())))
                .sorted(Comparator.comparing(AppUser::getUsername, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // ---- views -----------------------------------------------------------------------------------------------------------

    public record VacancyDto(Long id, String vacancyNo, Long postId, String postNo, Long unitId, String unit, Long designationId, String designation,
            Long gradeId, String grade, Vacancy.Cause cause, Long leavingEmployeeId, String leavingEmployee, LocalDate expectedDate, long daysToGo,
            boolean projected, Vacancy.Status status, Long sorId, String sorNo, String sorTitle, Long advertId, String advertNo,
            VacancyAdvert.Status advertStatus, long applications, LocalDate filledOn, String filledBy, String closedReason, Instant createdAt,
            Instant updatedAt, int alerts, Instant lastAlertAt) {}

    public record DeliveryDto(Long id, String username, AlertDelivery.Channel channel, String address, AlertDelivery.Status status, int attempts,
            String lastError, Instant sentAt, Instant readAt) {}

    public record AlertDto(Long id, int leadDays, LocalDate expectedDate, String title, Instant raisedAt, List<DeliveryDto> deliveries) {}

    public record Detail(VacancyDto vacancy, List<AlertDto> alerts) {}

    @Transactional(readOnly = true)
    public List<VacancyDto> list() {
        requireView();
        Views views = views();
        List<Vacancy> all = vacancies.findAllByOrderByIdDesc();
        Map<Long, List<VacancyAlert>> byVacancy = alerts.findByVacancyIdIn(all.stream().map(Vacancy::getId).toList()).stream()
                .collect(Collectors.groupingBy(VacancyAlert::getVacancyId));
        return all.stream().map(v -> views.dto(v, byVacancy.getOrDefault(v.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public Detail get(Long id) {
        requireView();
        Vacancy v = vacancies.findById(id).orElseThrow(() -> new NotFoundException("Vacancy", id));
        List<VacancyAlert> raised = alerts.findByVacancyIdOrderByRaisedAtDescIdDesc(id);
        Map<Long, List<AlertDelivery>> sent = deliveries.findByAlertIdInOrderById(raised.stream().map(VacancyAlert::getId).toList()).stream()
                .collect(Collectors.groupingBy(AlertDelivery::getAlertId));
        Map<Long, Instant> read = notificationRecords.findAllById(sent.values().stream().flatMap(List::stream).map(AlertDelivery::getNotificationId)
                .filter(Objects::nonNull).toList()).stream().filter(n -> n.getReadAt() != null)
                .collect(Collectors.toMap(Notification::getId, Notification::getReadAt));
        List<AlertDto> list = raised.stream().map(a -> new AlertDto(a.getId(), a.getLeadDays(), a.getExpectedDate(), a.getTitle(), a.getRaisedAt(),
                sent.getOrDefault(a.getId(), List.of()).stream().map(d -> new DeliveryDto(d.getId(), d.getUsername(), d.getChannel(), d.getAddress(),
                        d.getStatus(), d.getAttempts(), d.getLastError(), d.getSentAt(), d.getNotificationId() == null ? null : read.get(d.getNotificationId())))
                        .toList())).toList();
        return new Detail(views().dto(v, raised), list);
    }

    /** Loaded once for a list, so each row needs no queries of its own. */
    private final class Views {
        final LocalDate today = LocalDate.now(clock);
        final StructureState state = structure.on(today);
        final Map<Long, Employee> staff = employees.findAll().stream().collect(Collectors.toMap(Employee::getId, Function.identity()));
        final Map<Long, String> designationNames = designationNames();
        final Map<Long, String> gradeNames = gradeNames();
        final Map<Long, List<SchemeOfRecruitment>> approved = schemes.findAll().stream()
                .filter(s -> s.getStatus() == SchemeOfRecruitment.Status.APPROVED).collect(Collectors.groupingBy(SchemeOfRecruitment::getDesignationId));
        final Map<Long, VacancyAdvert> advertById = adverts.findAll().stream().collect(Collectors.toMap(VacancyAdvert::getId, Function.identity()));
        final Map<Long, Long> applicationCount = applications.counts(JobApplication.Status.RECEIVED).stream()
                .collect(Collectors.toMap(JobApplicationRepository.Count::getAdvertId, JobApplicationRepository.Count::getTotal));
        final Map<Long, PostOccupancy> fillers = new HashMap<>();

        VacancyDto dto(Vacancy v, List<VacancyAlert> raised) {
            StructureState.PostNode p = state.getPosts().get(v.getPostId());
            Long designationId = p == null ? null : p.getDesignationId();
            Long gradeId = p == null ? null : p.getGradeId();
            StructureState.UnitNode u = p == null ? null : state.getUnits().get(p.getUnitId());
            SchemeOfRecruitment sor = scheme(designationId, gradeId);
            VacancyAdvert ad = v.getAdvertId() == null ? null : advertById.get(v.getAdvertId());
            Employee leaving = v.getLeavingEmployeeId() == null ? null : staff.get(v.getLeavingEmployeeId());
            String filledBy = null;
            if (v.getFilledOccupancyId() != null) {
                PostOccupancy o = fillers.computeIfAbsent(v.getFilledOccupancyId(), k -> occupancies.findById(k).orElse(null));
                Employee e = o == null ? null : staff.get(o.getEmployeeId());
                filledBy = e == null ? null : e.getEmployeeNo() + " " + e.getNameWithInitials();
            }
            return new VacancyDto(v.getId(), v.getVacancyNo(), v.getPostId(), p == null ? postNo(v.getPostId()) : p.getPostNo(),
                    p == null ? null : p.getUnitId(), u == null ? null : u.getData().nameEn(), designationId, designationNames.get(designationId), gradeId,
                    gradeNames.get(gradeId), v.getCause(), v.getLeavingEmployeeId(), leaving == null ? null : leaving.getEmployeeNo() + " " + leaving.getNameWithInitials(),
                    v.getExpectedDate(), ChronoUnit.DAYS.between(today, v.getExpectedDate()), v.isProjected(), v.getStatus(),
                    sor == null ? null : sor.getId(), sor == null ? null : sor.getSorNo(), sor == null ? null : sor.getTitle(), v.getAdvertId(),
                    ad == null ? null : ad.getAdvertNo(), ad == null ? null : ad.getStatus(), ad == null ? 0 : applicationCount.getOrDefault(ad.getId(), 0L),
                    v.getFilledOn(), filledBy, v.getClosedReason(), v.getCreatedAt(), v.getUpdatedAt(), raised.size(),
                    raised.stream().map(VacancyAlert::getRaisedAt).max(Comparator.naturalOrder()).orElse(null));
        }

        SchemeOfRecruitment scheme(Long designationId, Long gradeId) {
            List<SchemeOfRecruitment> list = approved.getOrDefault(designationId, List.of());
            return list.stream().filter(s -> gradeId != null && gradeId.equals(s.getGradeId())).findFirst()
                    .orElse(list.stream().filter(s -> s.getGradeId() == null).findFirst().orElse(null));
        }
    }

    private Views views() {
        return new Views();
    }

    private static void requireView() {
        if (!canView()) throw new lk.gov.ciaboc.hrms.common.OutOfScopeException("You cannot see the vacancy register.");
    }

    static boolean canView() {
        return CurrentUser.has(Permission.RECRUITMENT_MANAGE) || CurrentUser.has(Permission.RECRUITMENT_APPROVE)
                || CurrentUser.has(Permission.VACANCY_CONFIGURE) || CurrentUser.has(Permission.AUDIT_VIEW);
    }

    // ---- settings --------------------------------------------------------------------------------------------------------

    public record RecipientUser(String username, String displayName, boolean hasEmail, boolean canOpenVacancies) {}

    public record RecipientDto(Long id, AlertRecipient.Kind kind, String value, String label, List<RecipientUser> users) {}

    public record SettingsDto(List<Integer> leadDays, int retirementAge, int horizonDays, boolean emailEnabled, boolean mailServerReady,
            List<RecipientDto> recipients, String updatedBy, Instant updatedAt, List<Choice> roleChoices, List<Choice> userChoices) {}

    /** Roles and users a configurer may add as recipients; empty for those who can only look. */
    public record Choice(String value, String label) {}

    public record SettingsInput(List<Integer> leadDays, Integer retirementAge, Integer horizonDays, Boolean emailEnabled) {}

    @Transactional(readOnly = true)
    public SettingsDto settingsView() {
        requireView();
        VacancySetting s = setting();
        LocalDate today = LocalDate.now(clock);
        List<AppUser> everyone = users.findAll().stream().filter(AppUser::isActive).toList();
        Map<String, String> roleNames = roles.findAll().stream().collect(Collectors.toMap(r -> r.getCode().toUpperCase(), r -> r.getName(), (a, b) -> a));
        List<RecipientDto> list = recipients.findAllByOrderByKindAscValueAsc().stream().map(r -> {
            List<AppUser> who = r.getKind() == AlertRecipient.Kind.USER
                    ? everyone.stream().filter(u -> u.getUsername().equalsIgnoreCase(r.getValue())).toList()
                    : everyone.stream().filter(u -> u.current(today).stream().anyMatch(a -> a.getRole().getCode().equalsIgnoreCase(r.getValue()))).toList();
            String label = r.getKind() == AlertRecipient.Kind.ROLE ? roleNames.getOrDefault(r.getValue().toUpperCase(), r.getValue())
                    : who.stream().findFirst().map(AppUser::getDisplayName).orElse(r.getValue() + " (no such active user)");
            return new RecipientDto(r.getId(), r.getKind(), r.getValue(), label, who.stream().map(u -> new RecipientUser(u.getUsername(), u.getDisplayName(),
                    u.getEmail() != null && !u.getEmail().isBlank(), viewer(u, today))).toList());
        }).toList();
        boolean configurer = CurrentUser.has(Permission.VACANCY_CONFIGURE);
        List<Choice> roleChoices = !configurer ? List.of() : roles.findAll().stream().sorted(Comparator.comparing(lk.gov.ciaboc.hrms.security.AppRole::getName))
                .map(r -> new Choice(r.getCode().toUpperCase(), r.getName())).toList();
        List<Choice> userChoices = !configurer ? List.of() : everyone.stream().sorted(Comparator.comparing(AppUser::getDisplayName, String.CASE_INSENSITIVE_ORDER))
                .map(u -> new Choice(u.getUsername(), u.getDisplayName() + " (" + u.getUsername() + ")")).toList();
        return new SettingsDto(s.leads(), s.getRetirementAge(), s.getHorizonDays(), s.isEmailEnabled(), mailer.configured(), list, s.getUpdatedBy(),
                s.getUpdatedAt(), roleChoices, userChoices);
    }

    private static boolean viewer(AppUser u, LocalDate today) {
        Set<Permission> p = u.grants(today).keySet();
        return p.contains(Permission.RECRUITMENT_MANAGE) || p.contains(Permission.RECRUITMENT_APPROVE) || p.contains(Permission.VACANCY_CONFIGURE)
                || p.contains(Permission.AUDIT_VIEW);
    }

    @Transactional
    public SettingsDto updateSettings(SettingsInput in) {
        VacancySetting s = setting();
        List<Integer> leads = in.leadDays() == null ? List.of() : in.leadDays().stream().filter(Objects::nonNull).distinct().sorted(Comparator.reverseOrder()).toList();
        if (leads.isEmpty()) throw new BusinessException("Enter at least one lead time, for example 90, 60 and 30 days.");
        if (leads.size() > 10) throw new BusinessException("Use at most 10 lead times.");
        if (leads.stream().anyMatch(l -> l < 0 || l > 365)) throw new BusinessException("Each lead time must be from 0 to 365 days.");
        int age = in.retirementAge() == null ? s.getRetirementAge() : in.retirementAge();
        if (age < 50 || age > 70) throw new BusinessException("The retirement age must be from 50 to 70.");
        int horizon = in.horizonDays() == null ? s.getHorizonDays() : in.horizonDays();
        if (horizon < 30 || horizon > 1095) throw new BusinessException("The register can look ahead from 30 to 1095 days.");
        if (horizon < leads.getFirst()) throw new BusinessException("The look-ahead must be at least the longest lead time (" + leads.getFirst() + " days).");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("leadDaysBefore", s.getLeadDays());
        d.put("retirementAgeBefore", s.getRetirementAge());
        d.put("horizonDaysBefore", s.getHorizonDays());
        d.put("emailEnabledBefore", s.isEmailEnabled());
        s.setLeadDays(leads.stream().map(String::valueOf).collect(Collectors.joining(",")));
        s.setRetirementAge(age);
        s.setHorizonDays(horizon);
        if (in.emailEnabled() != null) s.setEmailEnabled(in.emailEnabled());
        s.setUpdatedBy(CurrentUser.name());
        s.setUpdatedAt(Instant.now(clock));
        d.put("leadDays", s.getLeadDays());
        d.put("retirementAge", age);
        d.put("horizonDays", horizon);
        d.put("emailEnabled", s.isEmailEnabled());
        audit.record("SETTINGS", "VacancySetting", 1L, "Changed the vacancy alert settings", null, d);
        settings.flush();
        return settingsView();
    }

    @Transactional
    public SettingsDto addRecipient(AlertRecipient.Kind kind, String value) {
        if (kind == null || value == null || value.isBlank()) throw new BusinessException("Choose a role or a user.");
        String v = kind == AlertRecipient.Kind.ROLE ? value.trim().toUpperCase(Locale.ROOT) : value.trim();
        if (kind == AlertRecipient.Kind.ROLE && roles.findByCodeIn(List.of(v)).isEmpty()) throw new BusinessException("There is no role " + v + ".");
        if (kind == AlertRecipient.Kind.USER && users.findByUsernameIgnoreCase(v).isEmpty()) throw new BusinessException("There is no user " + v + ".");
        if (recipients.existsByKindAndValueIgnoreCase(kind, v)) throw new BusinessException("Already on the list.");
        AlertRecipient r = new AlertRecipient();
        r.setKind(kind);
        r.setValue(v);
        recipients.saveAndFlush(r);
        audit.record("SETTINGS", "VacancySetting", 1L, "Vacancy alerts now also go to " + kind.name().toLowerCase() + " " + v);
        return settingsView();
    }

    @Transactional
    public SettingsDto removeRecipient(Long id) {
        AlertRecipient r = recipients.findById(id).orElseThrow(() -> new NotFoundException("Recipient", id));
        recipients.delete(r);
        recipients.flush();
        audit.record("SETTINGS", "VacancySetting", 1L, "Vacancy alerts no longer go to " + r.getKind().name().toLowerCase() + " " + r.getValue());
        return settingsView();
    }

    /** Tries a failed email again. */
    @Transactional
    public void retry(Long deliveryId) {
        AlertDelivery d = deliveries.findById(deliveryId).orElseThrow(() -> new NotFoundException("Delivery", deliveryId));
        if (d.getChannel() != AlertDelivery.Channel.EMAIL || (d.getStatus() != AlertDelivery.Status.FAILED && d.getStatus() != AlertDelivery.Status.NO_ADDRESS
                && d.getStatus() != AlertDelivery.Status.NOT_CONFIGURED)) {
            throw new BusinessException("Only an email that was not delivered can be sent again.");
        }
        VacancyAlert a = alerts.findById(d.getAlertId()).orElseThrow();
        Vacancy v = vacancies.findById(a.getVacancyId()).orElseThrow();
        if (!v.getStatus().alerting()) throw new BusinessException("The vacancy is " + v.getStatus().name().toLowerCase() + ", so no more alerts are sent.");
        if (!mailer.configured()) throw new BusinessException("No mail server is set up for the HRMS.");
        AppUser u = users.findByUsernameIgnoreCase(d.getUsername()).orElseThrow();
        if (u.getEmail() == null || u.getEmail().isBlank()) throw new BusinessException(u.getDisplayName() + " has no official email address. Add it in Users first.");
        d.setAddress(u.getEmail());
        d.setStatus(AlertDelivery.Status.PENDING);
        d.setAttempts(0);
        d.setLastError(null);
        audit.record("RETRY", "VacancyAlert", a.getId(), "Email alert to " + u.getUsername() + " queued again");
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------

    VacancySetting setting() {
        return settings.findById(1).orElseThrow();
    }

    private Map<Long, LocalDate> births(Collection<Employee> staff) {
        Map<Long, LocalDate> byPerson = persons.findAllById(staff.stream().map(Employee::getPersonId).filter(Objects::nonNull).toList()).stream()
                .filter(p -> p.getDateOfBirth() != null).collect(Collectors.toMap(Person::getId, Person::getDateOfBirth));
        Map<Long, LocalDate> out = new HashMap<>();
        for (Employee e : staff) if (e.getPersonId() != null && byPerson.containsKey(e.getPersonId())) out.put(e.getId(), byPerson.get(e.getPersonId()));
        return out;
    }

    private Map<Long, String> designationNames() {
        return designations.findAll().stream().collect(Collectors.toMap(Designation::getId, Designation::getNameEn));
    }

    private Map<Long, String> gradeNames() {
        return grades.findAll().stream().collect(Collectors.toMap(Grade::getId, Grade::getNameEn));
    }

    private String postLabel(Long postId, Context ctx) {
        StructureState.PostNode p = ctx.state().getPosts().get(postId);
        if (p == null) return postNo(postId);
        StructureState.UnitNode u = ctx.state().getUnits().get(p.getUnitId());
        return p.getPostNo() + " (" + ctx.designations().get(p.getDesignationId()) + (u == null ? "" : ", " + u.getData().nameEn()) + ")";
    }

    private String causeText(Vacancy v, Context ctx) {
        Employee e = v.getLeavingEmployeeId() == null ? null : ctx.employees().get(v.getLeavingEmployeeId());
        String who = e == null ? "" : " of " + e.getNameWithInitials();
        return switch (v.getCause()) {
            case RETIREMENT -> (v.isProjected() ? "retirement at " + ctx.setting().getRetirementAge() : "retirement") + who;
            case RESIGNATION -> "resignation" + who;
            case END_OF_CONTRACT -> "end of the contract" + who;
            case END_OF_SECONDMENT -> "end of the secondment" + who;
            case END_OF_SERVICE_PERIOD -> "end of the service period" + who;
            case TERMINATION -> "termination" + who;
            case DEATH -> "death" + who;
            case TRANSFER -> "transfer out" + who;
            case PROMOTION -> "promotion out" + who;
            case CADRE_INCREASE -> "new post from a cadre increase";
            case NEW_POST -> "post not yet filled";
            case OTHER -> "the holder leaves" + who;
        };
    }

    private String describe(Vacancy v, Context ctx) {
        return "post " + postLabel(v.getPostId(), ctx) + ", " + causeText(v, ctx) + ", from " + show(v.getExpectedDate());
    }

    private String postNo(Long postId) {
        return "#" + postId;
    }

    private static String show(LocalDate d) {
        return d.format(DAY);
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
