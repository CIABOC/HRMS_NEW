package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Where the CIABOC SSO is, and who the HRMS is to it. The browser uses the public address of the SSO; the HRMS server
 * fetches tokens and keys through the internal one, which is the same unless the two run side by side in Docker.
 */
@Component
public class SsoSettings {

    /** Registration ID: part of the sign-in addresses, /api/oauth2/authorization/sso and /api/login/oauth2/code/sso. */
    public static final String REGISTRATION = "sso";
    public static final String START_PATH = "/api/oauth2/authorization/" + REGISTRATION;
    public static final String CALLBACK_PATH = "/api/login/oauth2/code/" + REGISTRATION;
    public static final String NOTIFICATION_PATH = "/api/auth/backchannel-logout";
    /** Session attribute holding the ID token of the sign-in, for signing out of the SSO. */
    public static final String ID_TOKEN = "hrms.sso.id-token";

    private final String url;
    private final String internalUrl;
    private final String clientId;
    private final String clientSecret;
    private final String appUrl;

    public SsoSettings(@Value("${hrms.sso.url}") String url, @Value("${hrms.sso.internal-url:}") String internalUrl,
            @Value("${hrms.sso.client-id}") String clientId, @Value("${hrms.sso.client-secret:}") String clientSecret,
            @Value("${hrms.app-url:}") String appUrl) {
        this.url = trim(url);
        this.internalUrl = internalUrl == null || internalUrl.isBlank() ? this.url : trim(internalUrl);
        this.clientId = clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        this.appUrl = appUrl == null ? "" : trim(appUrl);
    }

    private static String trim(String s) {
        String t = s.trim();
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }

    /** The issuer: exactly the public address of the SSO. */
    public String url() {
        return url;
    }

    public String internalUrl() {
        return internalUrl;
    }

    public String clientId() {
        return clientId;
    }

    public String clientSecret() {
        return clientSecret;
    }

    /** The address people open the HRMS at, without a slash at the end; HRMS_APP_URL when set, otherwise as the request came in. */
    public String publicUrl(HttpServletRequest request) {
        if (!appUrl.isEmpty()) return appUrl;
        return trim(ServletUriComponentsBuilder.fromContextPath(request).replacePath(request.getContextPath()).build().toUriString());
    }

    /** The redirect address registered in the SSO; with no HRMS_APP_URL, Spring fills it in from the request. */
    public String redirectUriTemplate() {
        return appUrl.isEmpty() ? "{baseUrl}" + CALLBACK_PATH : appUrl + CALLBACK_PATH;
    }

    /** Where the browser goes to sign out of the SSO too; it comes back to the HRMS's home page. */
    public String endSessionUrl(String idToken, HttpServletRequest request) {
        return url + "/connect/logout?id_token_hint=" + enc(idToken) + "&post_logout_redirect_uri=" + enc(publicUrl(request) + "/");
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
