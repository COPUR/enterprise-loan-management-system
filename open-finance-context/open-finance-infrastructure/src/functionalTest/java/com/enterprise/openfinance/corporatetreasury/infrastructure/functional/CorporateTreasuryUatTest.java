package com.enterprise.openfinance.corporatetreasury.infrastructure.functional;

import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.ComponentScan;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItems;

@Tag("functional")
@Tag("e2e")
@Tag("uat")
@SpringBootTest(
        classes = CorporateTreasuryUatTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration"
)
class CorporateTreasuryUatTest {

    @LocalServerPort
    private int port;

    @BeforeEach
    void setUp() {
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    @Test
    void shouldCompleteCorporateTreasuryJourney() {
        Response accounts = request("CONS-TRSY-001")
                .queryParam("includeVirtual", true)
                .queryParam("masterAccountId", "ACC-M-001")
                .when()
                .get("/open-finance/v1/corporate/accounts")
                .then()
                .statusCode(200)
                .body("Data.Account.size()", greaterThan(1))
                .extract()
                .response();

        String masterAccountId = accounts.path("Data.Account.find { it.Virtual == false }.AccountId");

        request("CONS-TRSY-001")
                .when()
                .get("/open-finance/v1/corporate/accounts/{masterAccountId}/balances", masterAccountId)
                .then()
                .statusCode(200)
                .body("Data.Balance.size()", greaterThan(0));

        request("CONS-TRSY-001")
                .queryParam("accountId", masterAccountId)
                .queryParam("fromBookingDateTime", "2026-01-01T00:00:00Z")
                .queryParam("toBookingDateTime", "2026-12-31T00:00:00Z")
                .queryParam("page", 1)
                .queryParam("pageSize", 20)
                .when()
                .get("/open-finance/v1/corporate/transactions")
                .then()
                .statusCode(200)
                .body("Meta.TotalPages", greaterThanOrEqualTo(1));
    }

    @Test
    void shouldEnforceEntitlementAndDivisionAccess() {
        request("CONS-TRSY-RESTRICTED")
                .when()
                .get("/open-finance/v1/corporate/accounts/ACC-M-001/balances")
                .then()
                .statusCode(200)
                .body("Data.Balance[0].Amount.Amount", equalTo("****"));

        request("CONS-TRSY-001")
                .when()
                .get("/open-finance/v1/corporate/accounts/ACC-M-999/balances")
                .then()
                .statusCode(403)
                .body("code", equalTo("FORBIDDEN"));
    }

    @Test
    void shouldExposeSweepingTransactionsForReconciliation() {
        request("CONS-TRSY-001")
                .queryParam("fromBookingDateTime", "2026-01-01T00:00:00Z")
                .queryParam("toBookingDateTime", "2026-12-31T00:00:00Z")
                .when()
                .get("/open-finance/v1/corporate/transactions")
                .then()
                .statusCode(200)
                .body("Data.Transaction.TransactionCode", hasItems("SWEEP"));
    }

    private RequestSpecification request(String consentId) {
        return given().baseUri("http://localhost").port(port)
                .contentType("application/json")
                .accept("application/json")
                .header("Authorization", "DPoP functional-token")
                .header("DPoP", "functional-proof")
                .header("X-FAPI-Interaction-ID", "ix-corporate-treasury-functional")
                .header("x-fapi-financial-id", "TPP-001")
                .header("X-Consent-ID", consentId);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            SecurityAutoConfiguration.class,
            OAuth2ResourceServerAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.corporatetreasury.application",
            "com.enterprise.openfinance.corporatetreasury.infrastructure"
    })
    static class TestApplication {
    }
}
