package lk.gov.ciaboc.hrms.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * The connection to the CIABOC SSO (OpenID Connect, authorization code with PKCE). The addresses are written out instead
 * of discovered, so the HRMS also starts while the SSO is down, and so the browser and the server can use different ones.
 */
@Configuration
class SsoConfig {

    private static final Logger log = LoggerFactory.getLogger(SsoConfig.class);
    static final String LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout";

    @Bean
    ClientRegistrationRepository clientRegistrations(SsoSettings sso) {
        if (sso.clientSecret().isEmpty()) {
            log.warn("SSO_CLIENT_SECRET is not set: signing in through the SSO will fail until it is.");
        }
        log.info("Signing in through the SSO at {} as client {}", sso.url(), sso.clientId());
        return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId(SsoSettings.REGISTRATION)
                .clientId(sso.clientId())
                .clientSecret(sso.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(sso.redirectUriTemplate())
                .scope("openid", "profile", "email")
                .issuerUri(sso.url())
                .authorizationUri(sso.url() + "/oauth2/authorize")                                            // browser
                .providerConfigurationMetadata(Map.of("end_session_endpoint", sso.url() + "/connect/logout")) // browser
                .tokenUri(sso.internalUrl() + "/oauth2/token")                                               // server to server
                .jwkSetUri(sso.internalUrl() + "/oauth2/jwks")                                               // server to server
                .userNameAttributeName("preferred_username")
                .clientName("CIABOC SSO")
                .build());
    }

    /** Checks sign-out notifications from the SSO: signed by it, meant for the HRMS, not expired, and really a sign-out. */
    @Bean
    JwtDecoder signOutNotifications(SsoSettings sso) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(sso.internalUrl() + "/oauth2/jwks")
                .jwtProcessorCustomizer(processor -> processor.setJWSTypeVerifier(
                        new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType("logout+jwt"))))
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtIssuerValidator(sso.url()),
                new JwtClaimValidator<List<String>>("aud", audience -> audience != null && audience.contains(sso.clientId())),
                new JwtClaimValidator<Map<String, ?>>("events", events -> events != null && events.containsKey(LOGOUT_EVENT))));
        return decoder;
    }
}
