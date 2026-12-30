package lk.gov.ciaboc.hrms.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, AppUserRepository users, java.time.Clock clock,
            @Value("${hrms.public.allowed-origins:}") List<String> websiteOrigins) throws Exception {
        CsrfTokenRequestAttributeHandler csrf = new CsrfTokenRequestAttributeHandler();
        csrf.setCsrfRequestAttributeName(null); // load eagerly so the cookie is always issued
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/login", "/actuator/health/**", "/error").permitAll()
                        // The careers page: published vacancies and the application form, for anyone.
                        .requestMatchers("/api/public/**").permitAll()
                        .anyRequest().authenticated())
                // Public requests carry no session, so there is nothing for a forged request to borrow.
                .csrf(c -> c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()).csrfTokenRequestHandler(csrf)
                        .ignoringRequestMatchers("/api/public/**"))
                .cors(c -> c.configurationSource(websiteCors(websiteOrigins)))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterBefore(new AccountRefreshFilter(users, clock), AuthorizationFilter.class)
                .build();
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
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Sign-in goes through UserService; this only stops Spring Boot from creating a default account. */
    @Bean
    UserDetailsService noDefaultUser() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }

    /** Reloads the account on each request, so deactivating a user, changing roles or a dated assignment starting or ending takes effect at once. */
    static class AccountRefreshFilter extends OncePerRequestFilter {
        private final AppUserRepository users;
        private final java.time.Clock clock;

        AccountRefreshFilter(AppUserRepository users, java.time.Clock clock) {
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
                    context.setAuthentication(UserService.authentication(user.get(), java.time.LocalDate.now(clock)));
                } else if (request.getSession(false) != null) {
                    request.getSession(false).invalidate();
                }
                SecurityContextHolder.setContext(context);
            }
            chain.doFilter(request, response);
        }
    }
}
