package lk.gov.ciaboc.hrms.recruitment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lk.gov.ciaboc.hrms.attachment.Attachment;
import lk.gov.ciaboc.hrms.attachment.AttachmentService;
import lk.gov.ciaboc.hrms.audit.AuditService;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lk.gov.ciaboc.hrms.common.ImagePdf;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.common.RequestNumbers;
import lk.gov.ciaboc.hrms.masterdata.Designation;
import lk.gov.ciaboc.hrms.masterdata.DesignationRepository;
import lk.gov.ciaboc.hrms.masterdata.GradeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the public careers page shows and accepts. Nothing here needs a sign-in, so it only ever reveals published adverts,
 * and an applicant gets back nothing but their own reference number.
 */
@Service
@RequiredArgsConstructor
public class CareersService {

    /** Who recorded what an applicant sent, in the audit trail and on the CV. */
    static final String APPLICANT = "applicant (careers page)";
    static final long MAX_CV_BYTES = 5L * 1024 * 1024;
    private static final Pattern OLD_NIC = Pattern.compile("^[0-9]{9}[VX]$");
    private static final Pattern NEW_NIC = Pattern.compile("^[0-9]{12}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ]{9,15}$");

    private final VacancyAdvertRepository adverts;
    private final JobApplicationRepository applications;
    private final AttachmentService attachments;
    private final DesignationRepository designations;
    private final GradeRepository grades;
    private final RequestNumbers numbers;
    private final AuditService audit;
    private final Clock clock;

    public record PublicVacancy(String advertNo, String title, String designationEn, String designationSi, String designationTa, String grade,
            int posts, String description, String requirements, String selectionMethod, String salaryScale, LocalDate closingDate,
            Instant publishedAt) {}

    @Transactional(readOnly = true)
    public List<PublicVacancy> open() {
        Map<Long, Designation> d = designations.findAll().stream().collect(Collectors.toMap(Designation::getId, x -> x));
        return adverts.findByStatusAndClosingDateGreaterThanEqualOrderByClosingDateAscIdAsc(VacancyAdvert.Status.PUBLISHED, LocalDate.now(clock))
                .stream().map(a -> view(a, d.get(a.getDesignationId()))).toList();
    }

    @Transactional(readOnly = true)
    public PublicVacancy one(String advertNo) {
        VacancyAdvert a = openAdvert(advertNo);
        return view(a, designations.findById(a.getDesignationId()).orElseThrow());
    }

    private PublicVacancy view(VacancyAdvert a, Designation d) {
        String grade = a.getGradeId() == null ? null : grades.findById(a.getGradeId()).map(g -> g.getNameEn()).orElse(null);
        return new PublicVacancy(a.getAdvertNo(), a.getTitle(), d.getNameEn(), d.getNameSi(), d.getNameTa(), grade, a.getPostIds().size(),
                a.getDescription(), a.getRequirements(), a.getSelectionMethod(), a.getSalaryScale(), a.getClosingDate(), a.getPublishedAt());
    }

    private VacancyAdvert openAdvert(String advertNo) {
        return adverts.findByAdvertNo(advertNo == null ? "" : advertNo.trim().toUpperCase(Locale.ROOT))
                .filter(a -> a.acceptsApplications(LocalDate.now(clock)))
                .orElseThrow(() -> new NotFoundException("Open vacancy", advertNo));
    }

    public record Apply(String fullName, String nic, LocalDate dateOfBirth, String gender, String email, String phone, String address,
            String qualifications, String experience, boolean consent) {}

    public record Receipt(String applicationNo, String advertNo, String title) {}

    @Transactional
    public Receipt apply(String advertNo, Apply in, String cvName, byte[] cv, String ip) {
        VacancyAdvert a = openAdvert(advertNo);
        if (!in.consent()) throw new BusinessException("Tick the box to agree that CIABOC may keep and use your details for this recruitment.");
        String nic = nic(in.nic(), in.dateOfBirth(), LocalDate.now(clock));
        if (applications.existsByAdvertIdAndNic(a.getId(), nic)) {
            throw new BusinessException("An application with this NIC number has already been received for this vacancy.");
        }
        if (cv == null || cv.length == 0) throw new BusinessException("Attach your CV as a PDF file.");
        if (cv.length > MAX_CV_BYTES) throw new BusinessException("The CV is larger than 5 MB. Make the file smaller and try again.");
        if (!ImagePdf.isPdf(cv)) throw new BusinessException("The CV must be a PDF file. In Word, use File > Save As and choose PDF.");

        JobApplication j = new JobApplication();
        j.setApplicationNo(numbers.next("APP"));
        j.setAdvertId(a.getId());
        j.setFullName(RecruitmentService.required(in.fullName(), "Enter your full name.", 250));
        j.setNic(nic);
        j.setDateOfBirth(in.dateOfBirth());
        j.setGender(gender(in.gender()));
        String email = RecruitmentService.required(in.email(), "Enter your email address.", 200).toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) throw new BusinessException("Enter a valid email address.");
        j.setEmail(email);
        String phone = RecruitmentService.required(in.phone(), "Enter your telephone number.", 20);
        if (!PHONE.matcher(phone).matches()) throw new BusinessException("Enter a valid telephone number, for example 0771234567.");
        j.setPhone(phone);
        j.setAddress(RecruitmentService.required(in.address(), "Enter your postal address.", 1_000));
        j.setQualifications(RecruitmentService.required(in.qualifications(), "List your educational and professional qualifications.", 10_000));
        j.setExperience(RecruitmentService.optional(in.experience(), 10_000));
        Instant now = Instant.now(clock);
        j.setConsentAt(now);
        j.setSubmittedAt(now);
        j.setSubmittedIp(ip == null || ip.length() <= 64 ? ip : ip.substring(0, 64));
        applications.save(j);
        attachments.storeAs(APPLICANT, Attachment.OwnerType.JOB_APPLICATION, j.getId(), j.getApplicationNo(), cvName, cv);
        audit.recordAs(APPLICANT, "APPLY", "JobApplication", j.getId(), "Application " + j.getApplicationNo() + " received for " + a.getAdvertNo(),
                null, null);
        return new Receipt(j.getApplicationNo(), a.getAdvertNo(), a.getTitle());
    }

    /**
     * Checks a Sri Lankan NIC number and that its year of birth agrees with the date of birth given. Old numbers are nine
     * digits and V or X, starting with the last two digits of the year; new numbers are twelve digits, starting with the year.
     */
    static String nic(String raw, LocalDate dob, LocalDate today) {
        if (dob == null) throw new BusinessException("Enter your date of birth.");
        int age = Period.between(dob, today).getYears();
        if (dob.isAfter(today) || age < 16 || age > 80) throw new BusinessException("Check your date of birth.");
        String nic = raw == null ? "" : raw.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        int year;
        if (OLD_NIC.matcher(nic).matches()) year = 1900 + Integer.parseInt(nic.substring(0, 2));
        else if (NEW_NIC.matcher(nic).matches()) year = Integer.parseInt(nic.substring(0, 4));
        else throw new BusinessException("Enter your NIC number as 9 digits followed by V or X, or as 12 digits.");
        if (year != dob.getYear()) throw new BusinessException("The NIC number does not match the year of birth. Check both.");
        return nic;
    }

    private static String gender(String g) {
        if (g == null || g.isBlank()) return null;
        String v = g.trim().toUpperCase(Locale.ROOT);
        if (!List.of("MALE", "FEMALE", "OTHER").contains(v)) throw new BusinessException("Choose a gender from the list.");
        return v;
    }
}
