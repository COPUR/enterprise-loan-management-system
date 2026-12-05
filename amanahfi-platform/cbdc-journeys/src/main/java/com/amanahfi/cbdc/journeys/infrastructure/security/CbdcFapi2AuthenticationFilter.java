package com.amanahfi.cbdc.journeys.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class CbdcFapi2AuthenticationFilter extends OncePerRequestFilter {

    private final CbdcFapi2JwtDpopVerifier verifier;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    public CbdcFapi2AuthenticationFilter(
            CbdcFapi2JwtDpopVerifier verifier,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.verifier = verifier;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            CbdcFapi2JwtDpopVerifier.VerifiedPrincipal principal = verifier.verify(request);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    principal.authorities()
            );
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            filterChain.doFilter(request, response);
        } catch (AuthenticationException ex) {
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(request, response, ex);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
