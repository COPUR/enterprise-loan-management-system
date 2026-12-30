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
import java.util.Set;

public class CbdcFapi2AuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_DASHBOARD_ASSETS = Set.of(
            "/cbdc/dashboard",
            "/cbdc/dashboard/",
            "/cbdc/dashboard/index.html",
            "/cbdc/dashboard/styles.css",
            "/cbdc/dashboard/app.js"
    );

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
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String ctx = request.getContextPath();
        String path = (ctx != null && !ctx.isEmpty() && uri != null && uri.startsWith(ctx))
                ? uri.substring(ctx.length())
                : uri;
        return path != null
                && !path.contains("..")
                && ("/actuator/health".equals(path)
                || "/actuator/health/liveness".equals(path)
                || "/actuator/health/readiness".equals(path)
                || ("GET".equalsIgnoreCase(request.getMethod()) && PUBLIC_DASHBOARD_ASSETS.contains(path)));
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
