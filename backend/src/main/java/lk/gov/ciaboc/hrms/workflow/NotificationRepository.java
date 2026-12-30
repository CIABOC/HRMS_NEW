package lk.gov.ciaboc.hrms.workflow;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    @Query("select n from Notification n where lower(n.username) = lower(?1) order by n.createdAt desc, n.id desc limit 50")
    List<Notification> latest(String username);

    @Query("select count(n) from Notification n where lower(n.username) = lower(?1) and n.readAt is null")
    long unread(String username);

    @Modifying
    @Query("update Notification n set n.readAt = ?2 where lower(n.username) = lower(?1) and n.readAt is null")
    int readAll(String username, Instant at);
}
