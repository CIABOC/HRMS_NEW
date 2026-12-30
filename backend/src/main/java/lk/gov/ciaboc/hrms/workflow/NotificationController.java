package lk.gov.ciaboc.hrms.workflow;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService service;

    @GetMapping
    public NotificationService.Inbox mine() {
        return service.mine();
    }

    @PostMapping("/{id}/read")
    public void read(@PathVariable Long id) {
        service.read(id);
    }

    @PostMapping("/read-all")
    public void readAll() {
        service.readAll();
    }
}
