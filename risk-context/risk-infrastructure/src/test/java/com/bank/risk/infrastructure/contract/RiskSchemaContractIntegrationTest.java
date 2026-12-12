package com.bank.risk.infrastructure.contract;

import com.bank.risk.application.RiskAssessmentService;
import com.bank.risk.infrastructure.config.RiskTypedContractConfiguration;
import com.bank.risk.infrastructure.web.RiskController;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
class RiskSchemaContractIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.11-alpine")
            .withDatabaseName("risk_contract")
            .withUsername("risk_test")
            .withPassword("risk-test-secret");

    @Test
    void shouldMigrateRiskSchemaAndSeedSampleDataInPostgres() throws Exception {
        var result = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration/risk", "classpath:db/sample-data/risk")
                .load()
                .migrate();

        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(2);

        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = conn.createStatement()) {
            ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM risk_assessments WHERE transaction_id = 'TX-SAMPLE-RSK-001'");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }

    @Test
    void shouldRejectUnknownJsonFieldsWhenUsingTypedContractConfiguration() throws Exception {
        RiskAssessmentService service = mock(RiskAssessmentService.class);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RiskController(service))
                .setMessageConverters(RiskTypedContractConfiguration.strictJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/v1/risk/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-1","amount":200,"currency":"AED","highRiskCountry":false,"velocityScore":10,"unexpectedField":"reject-me"}
                        """))
                .andExpect(status().isBadRequest());
    }
}
