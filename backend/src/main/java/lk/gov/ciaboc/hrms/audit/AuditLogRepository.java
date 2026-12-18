package lk.gov.ciaboc.hrms.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query("""
            select a from AuditLog a
            where (:entityType = '' or a.entityType = :entityType)
              and (:q = '' or lower(a.summary) like concat('%', lower(:q), '%') or lower(a.username) like concat('%', lower(:q), '%'))
            order by a.id desc""")
    Page<AuditLog> search(String entityType, String q, Pageable page);

    /** Sign-in history of one account (SRS 3.4.1). */
    @Query("""
            select a from AuditLog a
            where lower(a.username) = lower(:username) and a.action in ('LOGIN', 'LOGIN_FAILED', 'LOGOUT')
            order by a.id desc""")
    Page<AuditLog> logins(String username, Pageable page);
}
