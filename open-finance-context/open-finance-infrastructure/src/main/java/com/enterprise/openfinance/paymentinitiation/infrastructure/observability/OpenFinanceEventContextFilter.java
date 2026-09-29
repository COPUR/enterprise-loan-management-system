package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import com.enterprise.openfinance.paymentinitiation.infrastructure.rest.dto.PaymentErrorResponse;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBindingViolationException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Validates the request context that is later promoted to outbox columns and Kafka headers, so
 * every promoted value is structurally unable to carry PII: interaction and causation ids must be
 * UUIDs, traceparent must be W3C, and the tenant is the deployment binding. Every caller-asserted
 * X-Tenant-ID value must equal the binding exactly; any other value, including an empty or padded
 * one, is rejected here with 403, before any state mutation (XD-08(6)). A repeated
 * X-FAPI-Interaction-ID is rejected with 400, as a malformed one is.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OpenFinanceEventContextFilter extends OncePerRequestFilter {

    private static final String INTERACTION_ID_HEADER = "X-FAPI-Interaction-ID";
    private static final String TENANT_ID_HEADER = "X-Tenant-ID";

    /** W3C trace-context traceparent, the only form promoted to MDC, outbox and audit rows. */
    public static final Pattern W3C_TRACEPARENT = Pattern.compile(
            "^[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final ObjectMapper ERROR_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final TenantBinding tenantBinding;

    public OpenFinanceEventContextFilter(TenantBinding tenantBinding) {
        this.tenantBinding = tenantBinding;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            MDC.put("tenantId", tenantBinding.tenantId());
            List<String> suppliedInteractionIds = headerValues(request, INTERACTION_ID_HEADER);
            String correlationId = suppliedInteractionIds.size() == 1
                    ? uuidOrNull(suppliedInteractionIds.getFirst())
                    : null;
            // Present but malformed, or repeated: a repeated header is not one UUID (as in the consent service).
            boolean malformedInteractionId = !suppliedInteractionIds.isEmpty() && correlationId == null;
            if (correlationId == null) {
                correlationId = UUID.randomUUID().toString();
            }
            MDC.put("correlationId", correlationId);
            response.setHeader(INTERACTION_ID_HEADER, correlationId);

            if (malformedInteractionId) {
                reject(response, HttpServletResponse.SC_BAD_REQUEST, "INVALID_REQUEST",
                        INTERACTION_ID_HEADER + " header must be a UUID", correlationId);
                return;
            }
            try {
                // Every present value, not only the first, must equal the binding (XD-08(6)).
                headerValues(request, TENANT_ID_HEADER).forEach(tenantBinding::requireMatches);
            } catch (TenantBindingViolationException mismatch) {
                reject(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                        mismatch.getMessage(), correlationId);
                return;
            }

            String causationId = uuidOrNull(request.getHeader("X-Causation-ID"));
            if (causationId != null) {
                MDC.put("causationId", causationId);
            }
            String traceparent = request.getHeader("traceparent");
            if (traceparent != null && W3C_TRACEPARENT.matcher(traceparent).matches()) {
                MDC.put("traceparent", traceparent);
            }
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
            if (previous != null) {
                MDC.setContextMap(previous);
            }
        }
    }

    private static List<String> headerValues(HttpServletRequest request, String name) {
        Enumeration<String> values = request.getHeaders(name);
        return values == null ? List.of() : Collections.list(values);
    }

    /** Accepts only the canonical 8-4-4-4-12 form; RFC 4122 hex digits are case-insensitive. */
    private static String uuidOrNull(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value) ? value : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static void reject(
            HttpServletResponse response,
            int status,
            String code,
            String message,
            String interactionId
    ) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getOutputStream().write(
                ERROR_MAPPER.writeValueAsBytes(PaymentErrorResponse.of(code, message, interactionId)));
    }
}
