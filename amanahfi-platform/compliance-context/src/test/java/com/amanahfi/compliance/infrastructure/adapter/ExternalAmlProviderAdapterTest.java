package com.amanahfi.compliance.infrastructure.adapter;

import com.amanahfi.compliance.domain.check.AmlScreeningResult;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.RiskScore;
import com.amanahfi.compliance.port.out.AmlProviderUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExternalAmlProviderAdapterTest {

    @Test
    void shouldRequireProductionConfigurationWhenEnabled() {
        RestTemplateBuilder builder = mock(RestTemplateBuilder.class);
        when(builder.build()).thenReturn(mock(RestTemplate.class));

        assertThatThrownBy(() -> new ExternalAmlProviderAdapter(builder, "http://aml", "real-key", true))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("HTTPS");
        assertThatThrownBy(() -> new ExternalAmlProviderAdapter(builder, "https://aml", "demo-key", true))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("injected API key");
    }

    @Test
    void shouldFailClosedWhenDisabledOrProviderFails() {
        RestTemplateBuilder builder = mock(RestTemplateBuilder.class);
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(builder.build()).thenReturn(restTemplate);
        ExternalAmlProviderAdapter disabled = new ExternalAmlProviderAdapter(builder, "", "", false);

        assertThatThrownBy(() -> disabled.performScreening("CUST-1", CheckType.CUSTOMER_ONBOARDING))
            .isInstanceOf(AmlProviderUnavailableException.class)
            .hasMessageContaining("disabled");

        ExternalAmlProviderAdapter enabled = new ExternalAmlProviderAdapter(builder, "https://aml.example", "vault-key", true);
        when(restTemplate.exchange(eq("https://aml.example/v1/screenings"), eq(HttpMethod.POST),
            org.mockito.ArgumentMatchers.<HttpEntity<?>>any(),
            org.mockito.ArgumentMatchers.<ParameterizedTypeReference<Map<String, Object>>>any()))
            .thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> enabled.performScreening("CUST-1", CheckType.CUSTOMER_ONBOARDING))
            .isInstanceOf(AmlProviderUnavailableException.class)
            .hasMessageContaining("failed");
    }

    @Test
    void shouldMapARealProviderResponse() {
        RestTemplateBuilder builder = mock(RestTemplateBuilder.class);
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(builder.build()).thenReturn(restTemplate);
        when(restTemplate.exchange(eq("https://aml.example/v1/screenings"), eq(HttpMethod.POST),
            org.mockito.ArgumentMatchers.<HttpEntity<?>>any(),
            org.mockito.ArgumentMatchers.<ParameterizedTypeReference<Map<String, Object>>>any()))
            .thenReturn(ResponseEntity.ok(Map.of(
                "entityId", "CUST-1",
                "riskScore", 90,
                "riskLevel", "HIGH",
                "matches", List.of("sanctions-match"),
                "recommendations", List.of("manual-review"),
                "providerId", "AML-1"
            )));
        ExternalAmlProviderAdapter adapter = new ExternalAmlProviderAdapter(
            builder, "https://aml.example", "vault-key", true
        );

        AmlScreeningResult result = adapter.performScreening("CUST-1", CheckType.CUSTOMER_ONBOARDING);

        assertThat(result.getRiskScore()).isEqualTo(RiskScore.CRITICAL);
        assertThat(result.isHighRisk()).isTrue();
        assertThat(result.getWatchlistMatches()).containsExactly("sanctions-match");
    }
}
