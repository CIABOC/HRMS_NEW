package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import jakarta.servlet.http.HttpSessionListener;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * The open HRMS sessions and the SSO session each one belongs to, so that a sign-out notification from the SSO can end
 * them. In memory: the HRMS runs as one server. Sessions are lost on a restart anyway, so nothing is lost with them.
 */
@Component
public class SsoSessions implements HttpSessionListener, HttpSessionIdListener {

    record Open(HttpSession session, String sid, String subject, String username) {}

    private final Map<String, Open> open = new ConcurrentHashMap<>();

    void add(HttpSession session, String sid, String subject, String username) {
        open.put(session.getId(), new Open(session, sid, subject, username));
    }

    /** Ends the session of the SSO session sid; without a sid, every session of the person. Returns the usernames signed out. */
    List<String> end(String sid, String subject) {
        List<Open> ending = open.values().stream()
                .filter(o -> sid != null ? sid.equals(o.sid()) : subject != null && subject.equals(o.subject()))
                .toList();
        for (Open o : ending) {
            open.remove(o.session().getId(), o);
            try {
                o.session().invalidate();
            } catch (IllegalStateException alreadyEnded) {
                // nothing left to do
            }
        }
        return ending.stream().map(Open::username).distinct().toList();
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        open.remove(event.getSession().getId());
    }

    @Override
    public void sessionIdChanged(HttpSessionEvent event, String oldSessionId) {
        Open o = open.remove(oldSessionId);
        if (o != null) open.put(event.getSession().getId(), o);
    }
}
