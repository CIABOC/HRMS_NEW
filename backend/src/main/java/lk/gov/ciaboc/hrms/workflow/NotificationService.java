package lk.gov.ciaboc.hrms.workflow;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import lk.gov.ciaboc.hrms.common.NotFoundException;
import lk.gov.ciaboc.hrms.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** In-application notifications. Saved in the caller's transaction, so a rolled-back action sends nothing. */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository repository;

    @Transactional
    public void send(Collection<String> usernames, String title, String link) {
        Set<String> once = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String u : usernames) {
            if (u == null || u.isBlank() || !once.add(u)) continue;
            Notification n = new Notification();
            n.setUsername(u);
            n.setTitle(title.length() > 300 ? title.substring(0, 300) : title);
            n.setLink(link);
            repository.save(n);
        }
    }

    /** One notification, returning its id so that its delivery can be traced. */
    @Transactional
    public Long sendOne(String username, String title, String link) {
        Notification n = new Notification();
        n.setUsername(username);
        n.setTitle(title.length() > 300 ? title.substring(0, 300) : title);
        n.setLink(link);
        return repository.save(n).getId();
    }

    public record Item(Long id, String title, String link, Instant createdAt, boolean read) {}

    public record Inbox(long unread, List<Item> items) {}

    @Transactional(readOnly = true)
    public Inbox mine() {
        String me = CurrentUser.name();
        return new Inbox(repository.unread(me), repository.latest(me).stream()
                .map(n -> new Item(n.getId(), n.getTitle(), n.getLink(), n.getCreatedAt(), n.getReadAt() != null)).toList());
    }

    @Transactional
    public void read(Long id) {
        Notification n = repository.findById(id).filter(x -> x.getUsername().equalsIgnoreCase(CurrentUser.name()))
                .orElseThrow(() -> new NotFoundException("Notification", id));
        if (n.getReadAt() == null) n.setReadAt(Instant.now());
    }

    @Transactional
    public void readAll() {
        repository.readAll(CurrentUser.name(), Instant.now());
    }
}
