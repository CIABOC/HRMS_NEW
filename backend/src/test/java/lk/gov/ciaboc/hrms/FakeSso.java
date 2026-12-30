package lk.gov.ciaboc.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stands in for the CIABOC SSO in tests: its token and key addresses, over real HTTP, with a key of its own. The browser
 * steps (signing in at the SSO) are skipped: a test registers the person who "signed in" and gets the code back.
 */
final class FakeSso {

    static final String CLIENT_ID = "hrms";
    static final String CLIENT_SECRET = "test-client-secret";
    static final String LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout";

    private record Pending(Map<String, Object> claims, String challenge, String redirectUri) {}

    private final ObjectMapper json = new ObjectMapper();
    private final RSAKey key;
    private final HttpServer server;
    private final Map<String, Pending> codes = new ConcurrentHashMap<>();

    FakeSso() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test-key").generate();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/oauth2/jwks", ex -> send(ex, 200, new JWKSet(key.toPublicJWK()).toJSONObject()));
        server.createContext("/oauth2/token", this::token);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Returns the code the SSO would give the browser after this person signed in. */
    String issue(Map<String, Object> claims, String challenge, String redirectUri) {
        String code = UUID.randomUUID().toString();
        codes.put(code, new Pending(claims, challenge, redirectUri));
        return code;
    }

    /** A sign-out notification, as the SSO sends it. */
    String logoutToken(String sid, String subject) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("events", Map.of(LOGOUT_EVENT, Map.of()));
        if (sid != null) claims.put("sid", sid);
        if (subject != null) claims.put("sub", subject);
        return sign(claims, new JOSEObjectType("logout+jwt"), CLIENT_ID, key);
    }

    /** Signs claims with the issuer, audience and times filled in. */
    String sign(Map<String, Object> claims, JOSEObjectType type, String audience, RSAKey with) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet.Builder b = new JWTClaimsSet.Builder().issuer(url()).audience(audience).issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(300)));
            claims.forEach(b::claim);
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(with.getKeyID()).type(type).build(), b.build());
            jwt.sign(new RSASSASigner(with));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    RSAKey key() {
        return key;
    }

    private void token(HttpExchange ex) throws IOException {
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
            int i = pair.indexOf('=');
            if (i > 0) form.put(dec(pair.substring(0, i)), dec(pair.substring(i + 1)));
        }
        String basic = "Basic " + Base64.getEncoder().encodeToString((CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
        if (!basic.equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            send(ex, 401, Map.of("error", "invalid_client"));
            return;
        }
        Pending p = form.get("code") == null ? null : codes.remove(form.get("code"));
        if (!"authorization_code".equals(form.get("grant_type")) || p == null || !p.redirectUri().equals(form.get("redirect_uri"))
                || form.get("code_verifier") == null || !p.challenge().equals(s256(form.get("code_verifier")))) {
            send(ex, 400, Map.of("error", "invalid_grant"));
            return;
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("access_token", UUID.randomUUID().toString());
        answer.put("token_type", "Bearer");
        answer.put("expires_in", 300);
        answer.put("scope", "openid profile email");
        answer.put("id_token", sign(p.claims(), JOSEObjectType.JWT, CLIENT_ID, key));
        send(ex, 200, answer);
    }

    private static String s256(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String dec(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsBytes(body);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }
}
