package com.enterprise.openfinance.personalfinancialdata.infrastructure.functional;

import com.enterprise.openfinance.personalfinancialdata.infrastructure.security.SecurityTestTokenFactory;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.test.context.ActiveProfiles;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;

@Tag("functional")
@Tag("e2e")
@SpringBootTest(
        classes = AccountInformationUatTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration",
                "openfinance.personalfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef",
                "openfinance.personalfinancialdata.persistence.mode=inmemory",
                "openfinance.personalfinancialdata.cache.mode=inmemory"
        }
)
@ActiveProfiles("test")
class AccountInformationUatTest {

    @LocalServerPort
    private int port;

    @BeforeEach
    void setUp() {
        RestAssured.baseURI = "http://localhost";
        RestAssured.port = port;
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    @Test
    void shouldCompleteRetailAccountInformationJourney() {
        Response accountsResponse = request("CONS-AIS-001", "GET", "/open-finance/v1/accounts", "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts")
                .then()
                .statusCode(200)
                .body("Data.Account.size()", greaterThan(0))
                .extract()
                .response();

        String accountId = accountsResponse.path("Data.Account[0].AccountId");

        request("CONS-AIS-001", "GET", "/open-finance/v1/accounts/" + accountId, "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts/{accountId}", accountId)
                .then()
                .statusCode(200)
                .body("Data.Account.AccountId", equalTo(accountId));

        request("CONS-AIS-001", "GET", "/open-finance/v1/accounts/" + accountId + "/balances", "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts/{accountId}/balances", accountId)
                .then()
                .statusCode(200)
                .body("Data.Balance.size()", greaterThan(0));

        request("CONS-AIS-001", "GET", "/open-finance/v1/accounts/" + accountId + "/transactions", "read_accounts read_balances read_transactions")
                .queryParam("fromBookingDateTime", "2026-01-01T00:00:00Z")
                .queryParam("toBookingDateTime", "2026-12-31T00:00:00Z")
                .queryParam("page", 1)
                .queryParam("pageSize", 50)
                .when()
                .get("/open-finance/v1/accounts/{accountId}/transactions", accountId)
                .then()
                .statusCode(200)
                .body("Meta.TotalPages", greaterThan(1));
    }

    @Test
    void shouldEnforceConsentScopesAndBolaProtection() {
        request("CONS-AIS-BAL-ONLY", "GET", "/open-finance/v1/accounts/ACC-001/transactions", "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts/ACC-001/transactions")
                .then()
                .statusCode(403)
                .body("code", equalTo("FORBIDDEN"));

        request("CONS-AIS-001", "GET", "/open-finance/v1/accounts/ACC-003", "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts/ACC-003")
                .then()
                .statusCode(403)
                .body("code", equalTo("FORBIDDEN"));
    }

    @Test
    void shouldSupportCorporateMultiCurrencyVisibility() {
        request("CONS-AIS-001", "GET", "/open-finance/v1/accounts", "read_accounts read_balances read_transactions")
                .when()
                .get("/open-finance/v1/accounts")
                .then()
                .statusCode(200)
                .body("Data.Account.findAll { it.Currency == 'USD' }.size()", greaterThan(0));
    }

    private RequestSpecification request(String consentId, String method, String path, String scopes) {
        String accessToken = SecurityTestTokenFactory.accessToken(scopes);
        String dpopProof = SecurityTestTokenFactory.dpopProof(method, "http://localhost:" + port + path, accessToken);
        return given()
                .contentType("application/json")
                .accept("application/json")
                .header("Authorization", "Bearer " + accessToken)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", "ix-personalfinancialdata-functional")
                .header("x-fapi-financial-id", "TPP-001")
                .header("X-Consent-ID", consentId);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            RedisAutoConfiguration.class,
            RedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.personalfinancialdata.application",
            "com.enterprise.openfinance.personalfinancialdata.infrastructure"
    })
    static class TestApplication {
    }
}
