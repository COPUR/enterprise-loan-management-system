package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties({CbdcFapi2SecurityProperties.class, CbdcTierLimitsProperties.class})
public class CbdcJourneysSecurityConfig {

    @Bean
    public CbdcRoleClaimsMapper cbdcRoleClaimsMapper(CbdcFapi2SecurityProperties properties) {
        return new KeycloakRoleClaimsMapper(properties.effectiveKeycloakClientId());
    }

    @Bean
    public CbdcFapi2JwtDpopVerifier cbdcFapi2JwtDpopVerifier(
            CbdcFapi2SecurityProperties properties,
            ObjectMapper objectMapper,
            Clock clock,
            CbdcRoleClaimsMapper cbdcRoleClaimsMapper
    ) {
        return new CbdcFapi2JwtDpopVerifier(properties, objectMapper, clock, cbdcRoleClaimsMapper);
    }

    @Bean
    public AuthenticationEntryPoint cbdcProblemEntryPoint(ObjectMapper objectMapper) {
        return (request, response, authException) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            Map<String, Object> problem = new LinkedHashMap<>();
            problem.put("type", "https://amanahfi.internal/problems/unauthorized");
            problem.put("title", "Unauthorized");
            problem.put("status", 401);
            problem.put("detail", authException.getMessage());
            problem.put("code", "unauthorized");
            problem.put("interactionId", request.getHeader("X-FAPI-Interaction-ID"));
            response.getWriter().write(objectMapper.writeValueAsString(problem));
        };
    }

    @Bean
    public AccessDeniedHandler cbdcProblemDeniedHandler(ObjectMapper objectMapper) {
        return (request, response, accessDeniedException) -> {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            Map<String, Object> problem = new LinkedHashMap<>();
            problem.put("type", "https://amanahfi.internal/problems/forbidden");
            problem.put("title", "Forbidden");
            problem.put("status", 403);
            problem.put("detail", "Insufficient scope or authority");
            problem.put("code", "forbidden");
            problem.put("interactionId", request.getHeader("X-FAPI-Interaction-ID"));
            response.getWriter().write(objectMapper.writeValueAsString(problem));
        };
    }

    @Bean
    public CbdcFapi2AuthenticationFilter cbdcFapi2AuthenticationFilter(
            CbdcFapi2JwtDpopVerifier verifier,
            AuthenticationEntryPoint cbdcProblemEntryPoint
    ) {
        return new CbdcFapi2AuthenticationFilter(verifier, cbdcProblemEntryPoint);
    }

    @Bean
    public FilterRegistrationBean<CbdcFapi2AuthenticationFilter> disableCbdcFapiServletAutoRegistration(
            CbdcFapi2AuthenticationFilter filter
    ) {
        FilterRegistrationBean<CbdcFapi2AuthenticationFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    public SecurityFilterChain cbdcJourneysSecurityFilterChain(
            HttpSecurity http,
            CbdcFapi2AuthenticationFilter filter,
            AuthenticationEntryPoint cbdcProblemEntryPoint,
            AccessDeniedHandler cbdcProblemDeniedHandler
    ) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/cbdc/dashboard",
                                "/cbdc/dashboard/",
                                "/cbdc/dashboard/index.html",
                                "/cbdc/dashboard/styles.css",
                                "/cbdc/dashboard/app.js"
                        ).permitAll()
                        .requestMatchers("/api/v1/cbdc/journeys/**", "/api/v1/cbdc/digital-dirham/**").authenticated()
                        .anyRequest().denyAll()
                )
                .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(cbdcProblemEntryPoint)
                        .accessDeniedHandler(cbdcProblemDeniedHandler))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"))
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }
}
