package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.iam.CbdcStepUpRequiredException;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ProblemDetailsResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** RFC 9470 step-up challenge: 401 with a DPoP WWW-Authenticate header listing the acceptable acr values. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CbdcIamExceptionHandler {

    @ExceptionHandler(CbdcStepUpRequiredException.class)
    public ResponseEntity<ProblemDetailsResponse> handleStepUp(CbdcStepUpRequiredException ex, HttpServletRequest request) {
        String challenge = "DPoP error=\"insufficient_user_authentication\", error_description=\""
                + ex.getMessage().replace("\"", "'") + "\", acr_values=\"" + String.join(" ", ex.requiredAcrValues()) + "\"";
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, challenge)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        "Unauthorized",
                        401,
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }
}
