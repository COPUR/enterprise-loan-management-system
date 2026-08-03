package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OpenFinanceEventContextFilter extends OncePerRequestFilter {

    private static final Pattern TRACEPARENT = Pattern.compile(
            "^[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final Pattern SAFE_CONTEXT = Pattern.compile("^[A-Za-z0-9._:@/-]{1,160}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            putSafe("correlationId", request.getHeader("X-FAPI-Interaction-ID"));
            putSafe("causationId", request.getHeader("X-Causation-ID"));
            putSafe("tenantId", request.getHeader("X-Tenant-ID"));
            putTraceparent(request.getHeader("traceparent"));
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
            if (previous != null) {
                MDC.setContextMap(previous);
            }
        }
    }

    private static void putSafe(String key, String value) {
        if (value != null && SAFE_CONTEXT.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    private static void putTraceparent(String value) {
        if (value != null && TRACEPARENT.matcher(value).matches()) {
            MDC.put("traceparent", value);
        }
    }
}
