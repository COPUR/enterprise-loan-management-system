package com.bank.parity.openfinance;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Local stand-in for the FAPI resource-server layer the monolith's open finance controllers sit behind.
 *
 * <p>What the monolith itself enforces, and the oracle keeps unchanged because it is controller code: the
 * {@code Authorization} header must start with {@code Bearer } or {@code DPoP } (consent: {@code DPoP } only), a
 * {@code DPoP} header must be present and non-blank (its content is never parsed), {@code X-FAPI-Interaction-ID}
 * and (data APIs) {@code X-Consent-ID} must be present, and the TPP is whatever {@code x-fapi-financial-id} says
 * ({@code UNKNOWN_TPP} when absent), checked against the consent's participant by the application services.
 *
 * <p>What the monolith does not have in any compiled form: token verification. open-finance-infrastructure compiles
 * no SecurityFilterChain for these capabilities (its FAPIAuthenticator is a Keycloak authenticator SPI under
 * {@code com.enterprise.openfinance.infrastructure.security}, excluded from the source set; DPoP proof checks exist
 * only in the separate services/openfinance-*-service builds). The oracle adds the closest local equivalent:
 * <ul>
 *   <li>Spring Security's own resource-server DSL is not used: in Spring Security 7 (the version
 *       open-finance-infrastructure runs on) {@code oauth2ResourceServer()} always verifies a DPoP proof for
 *       {@code Authorization: DPoP} requests, which would make the oracle stricter than the monolith.</li>
 *   <li>Data, payee and consent endpoints need an access token signed by the configured issuer (signature via
 *       JWKS, {@code iss}, {@code exp}/{@code nbf}); missing or invalid tokens get 401. {@code aud} is not checked.</li>
 *   <li>The token is read from {@code Authorization: Bearer <jwt>} or {@code Authorization: DPoP <jwt>}.
 *       The DPoP proof is not verified ({@code typ}, {@code jwk}, {@code htm}/{@code htu}, {@code ath},
 *       {@code jti} replay, {@code cnf.jkt} binding are not checked) and the token's {@code azp} is not bound to
 *       {@code x-fapi-financial-id}: the monolith does neither.</li>
 *   <li>{@code GET /open-finance/v1/atms} and {@code GET /open-finance/v1/products} are public open data: no token
 *       is needed or validated, so the controllers' own scheme check (400 for e.g. {@code Basic}) still applies.</li>
 *   <li>Principal name = {@code customer_id} claim, else {@code sub}; realm roles become {@code ROLE_*}, as in
 *       monolith-oracle. No open finance controller uses either.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class OpenFinanceOracleSecurityConfiguration {

    static final AuthenticationEntryPoint ENTRY_POINT = new BearerTokenAuthenticationEntryPoint();

    static final RequestMatcher OPEN_DATA = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/open-finance/v1/atms"),
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/open-finance/v1/products"));

    @Bean
    SecurityFilterChain openFinanceOracleFilterChain(HttpSecurity http, JwtDecoder jwtDecoder) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(OPEN_DATA).permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info", "/error").permitAll()
                        .anyRequest().authenticated())
                // Not oauth2ResourceServer(): in Spring Security 7 it always adds DPoP proof verification for
                // "Authorization: DPoP" requests, which the monolith does not do (see the class comment).
                .addFilterBefore(new FapiAccessTokenFilter(jwtDecoder, new FapiTokenResolver(),
                        authenticationConverter(), ENTRY_POINT), AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(ENTRY_POINT))
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${oracle.oidc.jwk-set-uri}") String jwkSetUri,
                          @Value("${oracle.oidc.issuer-uri}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    static Converter<Jwt, AbstractAuthenticationToken> authenticationConverter() {
        return jwt -> {
            String customerId = jwt.getClaimAsString("customer_id");
            String name = customerId != null && !customerId.isBlank() ? customerId : jwt.getSubject();
            return new JwtAuthenticationToken(jwt, realmRoles(jwt), name);
        };
    }

    static Collection<GrantedAuthority> realmRoles(Jwt jwt) {
        Set<String> roles = new LinkedHashSet<>();
        List<String> direct = jwt.getClaimAsStringList("roles");
        if (direct != null) {
            roles.addAll(direct);
        }
        Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
        if (realm != null && realm.get("roles") instanceof Collection<?> realmRoles) {
            realmRoles.forEach(r -> roles.add(String.valueOf(r)));
        }
        List<GrantedAuthority> authorities = new ArrayList<>();
        roles.forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r.toUpperCase())));
        return authorities;
    }

    /**
     * Verifies the access token when one is presented (Bearer or DPoP scheme) and makes it the authentication;
     * an invalid token gets 401 at once. Requests without a token stay anonymous and are refused (401) by the
     * authorization rules unless the endpoint is open data.
     */
    static final class FapiAccessTokenFilter extends OncePerRequestFilter {

        private final JwtDecoder decoder;
        private final BearerTokenResolver resolver;
        private final Converter<Jwt, AbstractAuthenticationToken> converter;
        private final AuthenticationEntryPoint entryPoint;

        FapiAccessTokenFilter(JwtDecoder decoder, BearerTokenResolver resolver,
                              Converter<Jwt, AbstractAuthenticationToken> converter, AuthenticationEntryPoint entryPoint) {
            this.decoder = decoder;
            this.resolver = resolver;
            this.converter = converter;
            this.entryPoint = entryPoint;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String token = resolver.resolve(request);
            if (token == null) {
                chain.doFilter(request, response);
                return;
            }
            AbstractAuthenticationToken authentication;
            try {
                authentication = converter.convert(decoder.decode(token));
            } catch (JwtException e) {
                SecurityContextHolder.clearContext();
                entryPoint.commence(request, response, new InvalidBearerTokenException(e.getMessage(), e));
                return;
            }
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            chain.doFilter(request, response);
        }
    }

    /** Reads the access token from a Bearer or DPoP Authorization header; never on the open-data endpoints. */
    static final class FapiTokenResolver implements BearerTokenResolver {

        @Override
        public String resolve(HttpServletRequest request) {
            if (OPEN_DATA.matches(request)) {
                return null;
            }
            String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authorization == null) {
                return null;
            }
            for (String scheme : List.of("Bearer ", "DPoP ")) {
                if (authorization.regionMatches(true, 0, scheme, 0, scheme.length())) {
                    String token = authorization.substring(scheme.length()).trim();
                    return token.isEmpty() ? null : token;
                }
            }
            return null;
        }
    }
}
