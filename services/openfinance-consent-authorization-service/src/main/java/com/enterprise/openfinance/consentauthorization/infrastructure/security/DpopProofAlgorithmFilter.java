package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSObject;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.text.ParseException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Refuses a DPoP proof whose JOSE header names an algorithm outside {@link DpopProofAlgorithms} (FAPI 2.0,
 * guardrails catalog section 2.A; XD-15 extended to proofs).
 * <p>
 * Spring Security 7's DPoP support verifies every RSA and EC proof algorithm (RS256 to RS512, PS256 to PS512,
 * ES256 to ES512, ES256K), and its configurer cannot be narrowed through {@code HttpSecurity}. This filter runs
 * before that authentication filter on requests that use the {@code DPoP} scheme with exactly one {@code DPoP}
 * header, the only requests Spring would verify a proof for. A signed proof whose algorithm is not configured is
 * answered with 401 {@code invalid_dpop_proof} before the access token, the proof signature or the consent is
 * looked at. Every other request passes unchanged: Spring reports a missing or repeated proof as
 * {@code invalid_request}, and it refuses a proof that is not a readable JWS (an unsigned JWT included) with the
 * same Nimbus parser this filter uses, after it has checked the access token.
 */
public final class DpopProofAlgorithmFilter extends OncePerRequestFilter {

    static final String DPOP_HEADER = "DPoP";
    static final OAuth2Error INVALID_DPOP_PROOF = new OAuth2Error("invalid_dpop_proof");

    private final DpopProofAlgorithms algorithms;
    private final AuthenticationEntryPoint entryPoint;

    public DpopProofAlgorithmFilter(DpopProofAlgorithms algorithms, AuthenticationEntryPoint entryPoint) {
        this.algorithms = algorithms;
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        List<String> proofs = proofs(request);
        if (usesDpopScheme(request) && proofs.size() == 1 && isRefused(algorithmOf(proofs.getFirst()))) {
            SecurityContextHolder.clearContext();
            entryPoint.commence(request, response, new OAuth2AuthenticationException(INVALID_DPOP_PROOF));
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean isRefused(JWSAlgorithm algorithm) {
        return algorithm != null && !algorithms.permits(algorithm);
    }

    private static List<String> proofs(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders(DPOP_HEADER);
        return headers == null ? List.of() : Collections.list(headers);
    }

    private static boolean usesDpopScheme(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        return StringUtils.startsWithIgnoreCase(authorization, OAuth2AccessToken.TokenType.DPOP.getValue());
    }

    /**
     * The proof's {@code alg}, or {@code null} when the value is not a JWS (including an unsigned JWT).
     */
    private static JWSAlgorithm algorithmOf(String proof) {
        try {
            return JWSObject.parse(proof).getHeader().getAlgorithm();
        } catch (ParseException | RuntimeException unreadable) {
            return null;
        }
    }
}
