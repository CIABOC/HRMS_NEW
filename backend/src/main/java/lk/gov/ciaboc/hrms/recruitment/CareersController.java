package lk.gov.ciaboc.hrms.recruitment;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import lk.gov.ciaboc.hrms.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * The public careers page: open vacancies, and the application form. No sign-in is needed, so the CIABOC website can
 * link to the page or read the list of vacancies from here.
 */
@RestController
@RequestMapping("/api/public/vacancies")
@RequiredArgsConstructor
public class CareersController {

    private final CareersService service;
    private final ApplicationLimiter limiter;

    @GetMapping
    public List<CareersService.PublicVacancy> open() {
        return service.open();
    }

    @GetMapping("/{advertNo}")
    public CareersService.PublicVacancy one(@PathVariable String advertNo) {
        return service.one(advertNo);
    }

    /** website is a trap field that people never see; automated form-fillers tend to fill it in. */
    @PostMapping(path = "/{advertNo}/applications", consumes = "multipart/form-data")
    public CareersService.Receipt apply(@PathVariable String advertNo,
            @RequestParam(required = false) String fullName, @RequestParam(required = false) String nic,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateOfBirth,
            @RequestParam(required = false) String gender, @RequestParam(required = false) String email,
            @RequestParam(required = false) String phone, @RequestParam(required = false) String address,
            @RequestParam(required = false) String qualifications, @RequestParam(required = false) String experience,
            @RequestParam(defaultValue = "false") boolean consent, @RequestParam(required = false) String website,
            @RequestParam(required = false) MultipartFile cv, HttpServletRequest request) throws IOException {
        String ip = request.getRemoteAddr();
        limiter.check(ip);
        if (website != null && !website.isBlank()) throw new BusinessException("Your application could not be accepted.");
        return service.apply(advertNo, new CareersService.Apply(fullName, nic, dateOfBirth, gender, email, phone, address, qualifications,
                experience, consent), cv == null ? null : cv.getOriginalFilename(), cv == null ? null : cv.getBytes(), ip);
    }
}
