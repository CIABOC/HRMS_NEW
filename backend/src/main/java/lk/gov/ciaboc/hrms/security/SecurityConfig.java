package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lk.gov.ciaboc.hrms.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * People sign in through the CIABOC SSO; the HRMS keeps its own session after that (cookie HRMS_SESSION). Every request is
 * checked here against the permissions the SSO gave: 401 without a session, 403 without the permission.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain api(HttpSecurity http, AppUserRepository users, UserService userService, SsoSessions sessions,
            SecurityContextRepository contexts, Clock clock,
            @Value("${hrms.public.allowed-origins:}") List<String> websiteOrigins) throws Exception {
        CsrfTokenRequestAttributeHandler csrf = new CsrfTokenRequestAttributeHandler();
        csrf.setCsrfRequestAttributeName(null); // load eagerly so the cookie is always issued
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**", "/error").permitAll()
                        // Signing in and out through the SSO. The sign-out notification is checked by its signature instead.
                        .requestMatchers("/api/oauth2/authorization/**", "/api/login/oauth2/code/**", SsoSettings.NOTIFICATION_PATH,
                                "/api/auth/logout").permitAll()
                        // The careers page: published vacancies and the application form, for anyone.
                        .requestMatchers("/api/public/**").permitAll()
                        .anyRequest().authenticated())
                .securityContext(c -> c.securityContextRepository(contexts))
                // Public requests carry no session, so there is nothing for a forged request to borrow. The SSO calls the
                // notification address server to server, without a browser.
                .csrf(c -> c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()).csrfTokenRequestHandler(csrf)
                        .ignoringRequestMatchers("/api/public/**", SsoSettings.NOTIFICATION_PATH))
                .cors(c -> c.configurationSource(websiteCors(websiteOrigins)))
                // The pages get 401 without a session and send the browser to the sign-in themselves.
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .requestCache(c -> c.requestCache(new NullRequestCache()))
                .oauth2Login(o -> o
                        .loginPage(SsoSettings.START_PATH)
                        .authorizationEndpoint(a -> a.baseUri("/api/oauth2/authorization"))
                        .redirectionEndpoint(r -> r.baseUri("/api/login/oauth2/code/*"))
                        // Who the person is and what they may do come in the ID token; there is nothing more to fetch.
                        .userInfoEndpoint(u -> u.oidcUserService(request -> new DefaultOidcUser(List.of(), request.getIdToken(), "preferred_username")))
                        // Tokens live in the session and end with it.
                        .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                        .successHandler(signedIn(userService, sessions, contexts, clock))
                        .failureHandler(signInFailed()))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterBefore(new AccountRefreshFilter(users, clock), AuthorizationFilter.class)
                .build();
    }

    /**
     * After the SSO has confirmed who signed in: records the sign-in, and replaces the SSO's token in the session by the
     * HRMS's own one, with the permissions and the units they are limited to, as on every later request.
     */
    private static AuthenticationSuccessHandler signedIn(UserService userService, SsoSessions sessions, SecurityContextRepository contexts,
            Clock clock) {
        return (request, response, authentication) -> {
            OidcUser person = (OidcUser) authentication.getPrincipal();
            AppUser user;
            try {
                user = userService.signedIn(SsoPerson.of(person.getIdToken()));
            } catch (BusinessException refused) {
                log.warn("Refused the sign-in of {} ({}): {}", person.getPreferredUsername(), person.getSubject(), refused.getMessage());
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) session.invalidate();
                response.sendRedirect("/?signin=refused");
                return;
            }
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UserService.authentication(user, LocalDate.now(clock)));
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            HttpSession session = request.getSession();
            session.setAttribute(SsoSettings.ID_TOKEN, person.getIdToken().getTokenValue());
            sessions.add(session, person.getClaimAsString("sid"), person.getSubject(), user.getUsername());
            response.sendRedirect("/");
        };
    }

    /** The SSO refused (for example, the person may not open the HRMS) or its answer was not valid. */
    private static AuthenticationFailureHandler signInFailed() {
        return (request, response, exception) -> {
            String code = exception instanceof OAuth2AuthenticationException e ? e.getError().getErrorCode() : "failed";
            log.warn("Sign-in through the SSO failed: {}", exception.getMessage());
            response.sendRedirect("/?signin=failed&error=" + URLEncoder.encode(code, StandardCharsets.UTF_8));
        };
    }

    /**
     * Lets the CIABOC website (HRMS_PUBLIC_ORIGINS, such as https://www.ciaboc.gov.lk) read the list of open vacancies
     * from its own pages. Only reading, and only the public vacancy list; nothing is allowed when no origin is configured.
     */
    static CorsConfigurationSource websiteCors(List<String> origins) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> allowed = origins.stream().map(String::trim).filter(o -> !o.isEmpty()).toList();
        if (!allowed.isEmpty()) {
            CorsConfiguration c = new CorsConfiguration();
            c.setAllowedOrigins(allowed);
            c.setAllowedMethods(List.of("GET"));
            c.setAllowCredentials(false);
            source.registerCorsConfiguration("/api/public/vacancies", c);
            source.registerCorsConfiguration("/api/public/vacancies/*", c);
        }
        return source;
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Reloads the account on each request, so a unit limit starting or ending, or a new sign-in with other permissions, takes effect at once. */
    static class AccountRefreshFilter extends OncePerRequestFilter {
        private final AppUserRepository users;
        private final Clock clock;

        AccountRefreshFilter(AppUserRepository users, Clock clock) {
            this.users = users;
            this.clock = clock;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            Authentication current = SecurityContextHolder.getContext().getAuthentication();
            if (current instanceof UsernamePasswordAuthenticationToken && current.getPrincipal() instanceof String name) {
                Optional<AppUser> user = users.findByUsernameIgnoreCase(name).filter(AppUser::isActive);
                var context = SecurityContextHolder.createEmptyContext();
                if (user.isPresent()) {
                    context.setAuthentication(UserService.authentication(user.get(), LocalDate.now(clock)));
                } else if (request.getSession(false) != null) {
                    request.getSession(false).invalidate();
                }
                SecurityContextHolder.setContext(context);
            }
            chain.doFilter(request, response);
        }
    }
}
