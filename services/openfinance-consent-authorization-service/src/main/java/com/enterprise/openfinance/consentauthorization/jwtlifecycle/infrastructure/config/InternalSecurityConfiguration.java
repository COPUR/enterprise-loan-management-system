package com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.security.InternalBearerAuthenticationFilter;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.security.InternalTokenAuthenticationEntryPoint;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableMethodSecurity(prePostEnabled = true)
public class InternalSecurityConfiguration {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            InternalBearerAuthenticationFilter internalBearerAuthenticationFilter,
            InternalTokenAuthenticationEntryPoint authenticationEntryPoint,
            ObjectMapper objectMapper
    ) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers("/internal/v1/**", "/open-finance/v1/**"))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/internal/v1/authenticate").permitAll()
                        .requestMatchers("/internal/v1/logout", "/internal/v1/business").authenticated()
                        .requestMatchers("/internal/v1/system/secrets/**").authenticated()
                        .requestMatchers("/open-finance/v1/consents/**").hasAnyRole("CUSTOMER", "TPP", "ADMIN")
                        .anyRequest().permitAll()
                )
                .addFilterBefore(internalBearerAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            ErrorResponse error = ErrorResponse.of(
                                    "FORBIDDEN",
                                    "Access denied",
                                    request.getHeader("X-FAPI-Interaction-ID")
                            );
                            response.getWriter().write(objectMapper.writeValueAsString(error));
                        })
                )
                .headers(Customizer.withDefaults());

        return http.build();
    }
}
