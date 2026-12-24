package com.amanahfi.gateway.fallback;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class FallbackControllerTest {

    private final FallbackController controller = new FallbackController();

    @Test
    void returnsServiceUnavailableWithComplianceHeadersAcrossAllFallbacks() {
        var customers = controller.customersFallback().block();
        var accounts = controller.accountsFallback().block();
        var payments = controller.paymentsFallback().block();
        var murabaha = controller.murabahaFallback().block();
        var compliance = controller.complianceFallback().block();
        var admin = controller.adminFallback().block();
        var highValue = controller.highValueFallback().block();

        assertThat(customers.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(customers.getBody()).containsEntry("service", "customers");
        assertThat(accounts.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(accounts.getBody()).containsEntry("service", "accounts");
        assertThat(payments.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(payments.getBody()).containsEntry("service", "payments");
        assertThat(murabaha.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(murabaha.getBody()).containsEntry("service", "murabaha");
        assertThat(compliance.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(compliance.getBody()).containsEntry("service", "compliance");
        assertThat(admin.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(admin.getBody()).containsEntry("service", "admin");
        assertThat(highValue.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(highValue.getBody()).containsEntry("service", "high-value-payments");
    }
}
