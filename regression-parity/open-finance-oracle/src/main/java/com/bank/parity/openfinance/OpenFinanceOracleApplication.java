package com.bank.parity.openfinance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Primary;

import java.time.Clock;

/**
 * Boots the monolith's open finance controllers, application services and in-memory adapters for ten
 * capabilities (the seven OF-01..OF-07 read and consent capabilities plus requesttopay, LP-10,
 * recurringpayments, LP-08, and bulkpayments, LP-09). Every port of these
 * capabilities has exactly one implementation in the monolith, an in-memory
 * one with seed data ({@code ..infrastructure.persistence.InMemory*}, {@code ..cache.InMemory*}); there is no
 * {@code open-finance.persistence.mode} switch for them (that property only selects payment-initiation adapters).
 * So the oracle adds no persistence stand-ins. Two wiring fixes are needed because the monolith never boots these
 * capabilities together (its services/openfinance-*-service launchers each boot one):
 * <ul>
 *   <li>Each capability declares its own {@code Clock} bean (all {@code Clock.systemUTC()}), while
 *       AtmDataService, ProductDataService, ConsentManagementService, ConsentManagementController,
 *       PayRequestService, RecurringPaymentService and BulkPaymentService inject {@code Clock clock} by type. {@link #oracleClock()} is a {@code @Primary}
 *       {@code Clock.systemUTC()}.</li>
 *   <li>{@code ConsentExceptionHandler} is an unscoped {@code @RestControllerAdvice} with a catch-all
 *       {@code Exception} handler (500). Next to the other capabilities it would answer for every controller whose
 *       own advice is registered after it (registration follows scan order), and for errors outside any
 *       controller, turning their 400/403/404 into its 500. It is replaced by {@link ConsentOnlyExceptionHandler},
 *       the same handler methods limited to the consent controller, so each capability keeps its own advice
 *       whatever the scan order.</li>
 * </ul>
 * Excluded auto-configuration (DataSource/JPA/Flyway, Redis, Mongo, OpenTelemetry export): none of the ten
 * capabilities uses them; they are on the classpath only because open-finance-infrastructure declares them.
 * Spring Kafka is on the classpath without Boot's Kafka auto-configuration module, so nothing connects to Kafka.
 */
@SpringBootApplication
@ComponentScan(
        basePackages = {
                "com.bank.parity.openfinance",
                "com.enterprise.openfinance.atmdata",
                "com.enterprise.openfinance.productcatalog",
                "com.enterprise.openfinance.bankingmetadata",
                "com.enterprise.openfinance.accountinformation",
                "com.enterprise.openfinance.corporatetreasury",
                "com.enterprise.openfinance.payeeverification",
                "com.enterprise.openfinance.consent",
                "com.enterprise.openfinance.requesttopay",
                "com.enterprise.openfinance.recurringpayments",
                "com.enterprise.openfinance.bulkpayments"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = "com\\.enterprise\\.openfinance\\.consent\\.infrastructure\\.rest\\.ConsentExceptionHandler"))
public class OpenFinanceOracleApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpenFinanceOracleApplication.class, args);
    }

    @Bean
    @Primary
    Clock oracleClock() {
        return Clock.systemUTC();
    }
}
