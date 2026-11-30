package com.amanahfi.compliance.infrastructure.adapter;

import com.amanahfi.compliance.domain.check.AmlScreeningResult;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.RiskScore;
import com.amanahfi.compliance.port.out.ExternalAmlProvider;
import com.amanahfi.compliance.port.out.AmlProviderUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Adapter for external AML screening providers
 * Integrates with CBUAE-approved AML screening services
 */
@Component
@Slf4j
public class ExternalAmlProviderAdapter implements ExternalAmlProvider {

    private final RestTemplate restTemplate;
    private final String amlProviderUrl;
    private final String apiKey;
    private final boolean enabled;

    public ExternalAmlProviderAdapter(
            RestTemplateBuilder restTemplateBuilder,
            @Value("${compliance.aml.provider.url:}") String amlProviderUrl,
            @Value("${compliance.aml.provider.api-key:}") String apiKey,
            @Value("${compliance.aml.provider.enabled:false}") boolean enabled
    ) {
        this.restTemplate = restTemplateBuilder.build();
        this.amlProviderUrl = amlProviderUrl == null ? "" : amlProviderUrl.strip();
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.enabled = enabled;
        validateConfiguration();
    }

    @Override
    public AmlScreeningResult performScreening(String entityId, CheckType checkType) {
        log.info("Performing AML screening for entity: {} with check type: {}", entityId, checkType);
        
        if (!enabled) {
            throw unavailable("AML provider is disabled");
        }
        
        try {
            // Create screening request
            Map<String, Object> request = Map.of(
                "entityId", entityId,
                "checkType", checkType.toString(),
                "timestamp", LocalDateTime.now()
            );
            
            // Call external AML provider (mock implementation)
            Map<String, Object> response = performExternalCall(request);
            
            return mapToAmlScreeningResult(response);
            
        } catch (Exception e) {
            log.error("AML screening failed for entity {}; routing to mandatory review", entityId, e);
            throw unavailable("AML provider screening failed", e);
        }
    }

    @Override
    public AmlScreeningResult performEnhancedDueDiligence(String entityId, String additionalContext) {
        log.info("Performing enhanced due diligence for entity: {}", entityId);
        
        if (!enabled) {
            throw unavailable("AML provider is disabled");
        }
        
        try {
            // Enhanced screening with additional context
            Map<String, Object> request = Map.of(
                "entityId", entityId,
                "checkType", "ENHANCED_DUE_DILIGENCE",
                "additionalContext", additionalContext,
                "timestamp", LocalDateTime.now()
            );
            
            Map<String, Object> response = performExternalCall(request);
            
            return mapToAmlScreeningResult(response);
            
        } catch (Exception e) {
            log.error("Enhanced AML due diligence failed for entity {}; routing to mandatory review", entityId, e);
            throw unavailable("AML enhanced due diligence failed", e);
        }
    }

    @Override
    public boolean isAvailable() {
        if (!enabled) {
            return false;
        }
        
        try {
            // Health check call to external provider
            String healthUrl = amlProviderUrl + "/health";
            restTemplate.getForObject(healthUrl, String.class);
            return true;
        } catch (Exception e) {
            log.warn("AML provider health check failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String getProviderName() {
        return "CBUAE-Approved-AML-Provider";
    }

    // Private helper methods

    private Map<String, Object> performExternalCall(Map<String, Object> request) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-API-Key", apiKey);
        Map<String, Object> response = restTemplate.exchange(
            amlProviderUrl + "/v1/screenings",
            HttpMethod.POST,
            new HttpEntity<>(request, headers),
            new ParameterizedTypeReference<Map<String, Object>>() { }
        ).getBody();
        if (response == null) {
            throw new IllegalStateException("AML provider returned an empty response");
        }
        return response;
    }

    private AmlScreeningResult mapToAmlScreeningResult(Map<String, Object> response) {
        Object rawRiskScore = response.get("riskScore");
        if (!(rawRiskScore instanceof Number riskNumber)) {
            throw new IllegalArgumentException("AML response requires numeric riskScore");
        }
        int riskScore = riskNumber.intValue();
        String riskLevel = (String) response.get("riskLevel");
        List<String> matches = getStringList(response, "matches");
        List<String> recommendations = getStringList(response, "recommendations");
        
        return AmlScreeningResult.builder()
            .entityId((String) response.get("entityId"))
            .riskScore(RiskScore.fromValue(riskScore))
            .highRisk("HIGH".equals(riskLevel))
            .watchlistMatches(matches)
            .recommendations(recommendations)
            .screeningDate(LocalDateTime.now())
            .providerId((String) response.get("providerId"))
            .build();
    }

    private List<String> getStringList(Map<String, Object> response, String key) {
        Object value = response.getOrDefault(key, List.of());
        if (value instanceof List<?> listValue) {
            return listValue.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .collect(Collectors.toList());
        }
        return List.of();
    }

    private void validateConfiguration() {
        if (!enabled) {
            return;
        }
        if (!amlProviderUrl.startsWith("https://")) {
            throw new IllegalStateException("Enabled AML provider requires an HTTPS URL");
        }
        if (apiKey.isBlank() || apiKey.equalsIgnoreCase("demo-key") || apiKey.contains("change-me")) {
            throw new IllegalStateException("Enabled AML provider requires an externally injected API key");
        }
    }

    private static AmlProviderUnavailableException unavailable(String message) {
        return new AmlProviderUnavailableException(message);
    }

    private static AmlProviderUnavailableException unavailable(String message, Exception cause) {
        return cause instanceof AmlProviderUnavailableException unavailable
            ? unavailable
            : new AmlProviderUnavailableException(message, cause);
    }
}
