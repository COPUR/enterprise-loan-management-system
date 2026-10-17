package com.bank.parity.oracle;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The monolith's two security configurations live in shared-infrastructure, which compiles no sources, and
 * conflict with each other (same bean names, different URL rules). The oracle therefore enforces only what
 * the monolith's own controllers declare ({@code @PreAuthorize}), with the realm-role mapping the monolith's
 * JwtAuthenticationConverter intended ({@code roles}, falling back to {@code realm_access.roles}) and
 * {@code customer_id} (the platform contract's end-user claim; Keycloak's {@code sub} is a UUID), else
 * {@code sub}, as the principal name that the ownership expressions compare.
 * <p>{@code /__oracle/**} (the parity event recorder) is {@code permitAll} while {@code oracle.parity-endpoints.enabled}
 * is true: no token is needed, so the recorded payloads (names, amounts of the lane's synthetic data) are readable
 * by anyone who reaches the oracle port. That is acceptable for a parity lane and nowhere else; the flag is off by
 * default. Otherwise the rules are exactly the monolith-shaped ones above and the path is unmapped (401 without a
 * token, 404 with one).</p>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class OracleSecurityConfiguration {

    @Bean
    SecurityFilterChain oracleFilterChain(HttpSecurity http,
                                          @Value("${oracle.parity-endpoints.enabled:false}") boolean parityEndpoints)
            throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health/**", "/actuator/info", "/error").permitAll();
                    if (parityEndpoints) {
                        auth.requestMatchers("/__oracle/**").permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter())))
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
        RealmRoles roles = new RealmRoles();
        return jwt -> {
            String customerId = jwt.getClaimAsString("customer_id");
            String name = customerId != null && !customerId.isBlank() ? customerId : jwt.getSubject();
            return new JwtAuthenticationToken(jwt, roles.convert(jwt), name);
        };
    }

    static final class RealmRoles implements Converter<Jwt, Collection<GrantedAuthority>> {
        @Override
        public Collection<GrantedAuthority> convert(Jwt jwt) {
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
    }
}
