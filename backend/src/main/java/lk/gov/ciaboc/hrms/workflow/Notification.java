package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** A message shown to one user in the application. */
@Entity
@Getter
@Setter
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String username;
    private String title;
    private String link;
    private Instant createdAt = Instant.now();
    private Instant readAt;
}
