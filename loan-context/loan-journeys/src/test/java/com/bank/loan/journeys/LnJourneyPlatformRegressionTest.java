package com.bank.loan.journeys;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Clean replacement for archived DatabaseRegressionTest, ApiIntegrationRegressionTest,
 * and CacheRegressionTest backed by live Testcontainers PostgreSQL + Kafka.
 */
@Tag("nightly-lend")
@SpringBootTest(
    classes = LendJourneysApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
class LnJourneyPlatformRegressionTest extends AbstractLendJourneyContainersTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .apply(springSecurity())
            .build();
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void databaseFlywaySchemasAndTablesAreMigratedCleanly() {
        Integer tables = jdbcTemplate.queryForObject("""
            SELECT count(*)
            FROM information_schema.tables
            WHERE (table_schema = 'customer_service' AND table_name IN ('customers', 'event_outbox', 'event_inbox'))
               OR (table_schema = 'loan_service' AND table_name IN ('loans', 'loan_installments', 'event_outbox'))
               OR (table_schema = 'payment_processing' AND table_name = 'payment_transfers')
            """, Integer.class);
        assertThat(tables).isEqualTo(7);
    }

    @Test
    void apiEndpointsAndRbacEnforcementWorkEndToEnd() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/api/v1/loans/LOAN-NONEXISTENT")
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER"))))
            .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/payments/PAY-NONEXISTENT/confirm")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("cust-01")).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden());
    }

    @Test
    void kafkaPaymentFailureCompensationIsIdempotentlyDeduplicatedByInbox() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String customerId = "CUST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String payload = """
            {
              "eventId": "%s",
              "payload": {
                "eventId": "%s",
                "paymentId": "PAY-COMP-001",
                "customerId": "%s",
                "failureReason": "Insufficient settlement balance"
              }
            }
            """.formatted(eventId, eventId, customerId);

        kafkaTemplate.send("evt.pay.payment.failed.v1", customerId, payload).get();
        kafkaTemplate.send("evt.pay.payment.failed.v1", customerId, payload).get();

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Integer inboxRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM customer_service.event_inbox WHERE event_id = ?::uuid",
                Integer.class,
                eventId
            );
            assertThat(inboxRows).isEqualTo(1);
        });
    }
}
