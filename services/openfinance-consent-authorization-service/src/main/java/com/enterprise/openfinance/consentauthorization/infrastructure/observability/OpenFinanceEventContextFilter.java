package com.enterprise.openfinance.consentauthorization.infrastructure.observability;

import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.OAuthErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates the request's event context and places it in the MDC under {@link EventContextKeys}, so logs, error
 * bodies and outbox rows written by the request carry it (outbox HLD section 21.2 and ADR-008, XD-08).
 * <p>
 * Runs before Spring Security, so authentication failures are correlated too.
 * <ul>
 *     <li>{@code X-FAPI-Interaction-ID} must be a UUID; it is generated when absent and always echoed. A present
 *     but malformed value is rejected with 400 and never echoed.</li>
 *     <li>{@code X-Causation-ID} is kept only as a UUID and {@code traceparent} only in W3C format; other values
 *     are dropped, so outbox headers cannot carry personal data.</li>
 *     <li>The tenant is the configured one. A request {@code X-Tenant-ID} that differs is rejected with 403
 *     before any state change, without echoing either value.</li>
 * </ul>
 * On {@code /oauth2/**} the rejections use the OAuth error format ({@code invalid_request},
 * {@code access_denied}). The inbound {@code traceparent} is the validated context that is persisted; serializing
 * the active span is deferred until a tracing bridge is on the classpath.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OpenFinanceEventContextFilter extends OncePerRequestFilter {

    public static final String INTERACTION_ID_HEADER = "X-FAPI-Interaction-ID";
    static final String CAUSATION_ID_HEADER = "X-Causation-ID";
    static final String TENANT_ID_HEADER = "X-Tenant-ID";
    static final String TRACEPARENT_HEADER = "traceparent";

    private static final Pattern W3C_TRACEPARENT =
            Pattern.compile("^[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final int UUID_LENGTH = 36;
    private static final String OAUTH_PATH = "/oauth2";
    private static final List<String> CONTEXT_KEYS = List.of(
            EventContextKeys.CORRELATION_ID,
            EventContextKeys.CAUSATION_ID,
            EventContextKeys.TENANT_ID,
            EventContextKeys.TRACEPARENT);

    private final TenancyProperties tenancy;
    private final ObjectMapper objectMapper;

    public OpenFinanceEventContextFilter(TenancyProperties tenancy, ObjectMapper objectMapper) {
        this.tenancy = tenancy;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            CONTEXT_KEYS.forEach(MDC::remove);

            List<String> interactionIds = headerValues(request, INTERACTION_ID_HEADER);
            boolean interactionIdValid = interactionIds.isEmpty()
                    || (interactionIds.size() == 1 && isUuid(interactionIds.getFirst()));
            String interactionId = interactionIds.isEmpty() || !interactionIdValid
                    ? UUID.randomUUID().toString()
                    : interactionIds.getFirst();
            MDC.put(EventContextKeys.CORRELATION_ID, interactionId);
            MDC.put(EventContextKeys.TENANT_ID, tenancy.tenantId());
            response.setHeader(INTERACTION_ID_HEADER, interactionId);

            if (!interactionIdValid) {
                reject(request, response, HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
                        "X-FAPI-Interaction-ID must be a UUID", "invalid_request", interactionId);
                return;
            }
            if (!headerValues(request, TENANT_ID_HEADER).stream().allMatch(tenancy.tenantId()::equals)) {
                reject(request, response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Tenant context mismatch", "access_denied", interactionId);
                return;
            }

            String causationId = request.getHeader(CAUSATION_ID_HEADER);
            if (isUuid(causationId)) {
                MDC.put(EventContextKeys.CAUSATION_ID, causationId);
            }
            String traceparent = request.getHeader(TRACEPARENT_HEADER);
            if (traceparent != null && W3C_TRACEPARENT.matcher(traceparent).matches()) {
                MDC.put(EventContextKeys.TRACEPARENT, traceparent);
            }

            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
            if (previous != null) {
                MDC.setContextMap(previous);
            }
        }
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String message,
            String oauthError,
            String interactionId
    ) throws IOException {
        Object body = isOAuthPath(request)
                ? OAuthErrorResponse.of(oauthError, message)
                : ErrorResponse.of(code, message, interactionId);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }

    private static boolean isOAuthPath(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return path.equals(OAUTH_PATH) || path.startsWith(OAUTH_PATH + "/");
    }

    private static List<String> headerValues(HttpServletRequest request, String name) {
        Enumeration<String> values = request.getHeaders(name);
        return values == null ? List.of() : new ArrayList<>(Collections.list(values));
    }

    /**
     * RFC 4122 textual form only: {@link UUID#fromString(String)} alone also accepts shortened groups.
     */
    static boolean isUuid(String value) {
        if (value == null || value.length() != UUID_LENGTH) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
