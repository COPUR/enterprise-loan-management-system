package com.bank.compliance.infrastructure.contract;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.infrastructure.config.ComplianceTypedContractConfiguration;
import com.bank.compliance.infrastructure.web.ComplianceController;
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
class ComplianceSchemaContractIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.11-alpine")
            .withDatabaseName("compliance_contract")
            .withUsername("compliance_test")
            .withPassword("compliance-test-secret");

    @Test
    void shouldMigrateComplianceSchemaAndSeedSampleDataInPostgres() throws Exception {
        var result = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration/compliance", "classpath:db/sample-data/compliance")
                .load()
                .migrate();

        assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(2);

        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = conn.createStatement()) {
            ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM compliance_results WHERE transaction_id = 'TX-SAMPLE-CMP-001'");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }

    @Test
    void shouldRejectUnknownJsonFieldsWhenUsingTypedContractConfiguration() throws Exception {
        ComplianceScreeningService service = mock(ComplianceScreeningService.class);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ComplianceController(service))
                .setMessageConverters(ComplianceTypedContractConfiguration.strictJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-1","customerId":"C1","amount":100,"sanctionsHit":false,"kycVerified":true,"pep":false,"unexpectedField":"reject-me"}
                        """))
                .andExpect(status().isBadRequest());
    }
}
