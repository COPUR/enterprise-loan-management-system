package com.bank.parity.oracle;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Booted as the image runs it (no ORACLE_PARITY_ENDPOINTS): the parity endpoints do not exist and security
 * is the monolith-shaped one, so {@code /__oracle/**} behaves like any unknown path (401 without a token,
 * 404 with one) and nothing is open that was not open before.
 */
class OracleParityEndpointsOffTest {

    private static OracleFixture fixture;
    private static ConfigurableApplicationContext oracle;
    private static String base;

    @BeforeAll
    static void start() {
        fixture = new OracleFixture();
        oracle = fixture.startOracle();
        base = OracleFixture.baseUrl(oracle);
    }

    @AfterAll
    static void stop() {
        oracle.close();
        fixture.close();
    }

    @Test
    void theEventEndpointsAnswer404ToAnAuthenticatedCallerBecauseTheyDoNotExist() throws Exception {
        assertThat(fixture.call(base, "GET", "/__oracle/events", "banker", null).statusCode()).isEqualTo(404);
        assertThat(fixture.call(base, "GET", "/__oracle/events/watermark", "banker", null).statusCode()).isEqualTo(404);
        assertThat(oracle.containsBean("oracleEventRecorder")).as("recorder bean").isFalse();
    }

    @Test
    void securityStaysAsTodayAnonymousIsRefusedEverywhereButHealth() throws Exception {
        assertThat(fixture.call(base, "GET", "/__oracle/events", "anonymous", null).statusCode()).isEqualTo(401);
        assertThat(fixture.call(base, "GET", "/__oracle/events/watermark", "anonymous", null).statusCode()).isEqualTo(401);
        assertThat(fixture.call(base, "GET", "/api/v1/loans/LOAN-00000000", "anonymous", null).statusCode()).isEqualTo(401);
        assertThat(fixture.call(base, "GET", "/actuator/health", "anonymous", null).statusCode()).isEqualTo(200);
    }
}
