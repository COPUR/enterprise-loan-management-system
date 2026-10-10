package com.bank.parity.oracle;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Boots the monolith's plain controllers, application services and working adapters.
 * <ul>
 *   <li>{@code ..web.enhanced..} is excluded: its mappings are identical to the plain controllers', so both
 *       cannot load; the plain ones match the published OpenAPI and the existing tests.</li>
 *   <li>{@code payment.infrastructure.fraud..} is excluded: three FraudDetectionService beans and duplicate
 *       bean names stop the context; the monolith's rule adapter in {@code ..external..} stays.</li>
 *   <li>The loan and customer JPA adapters are excluded (no entity mapping); see the in-memory adapters here.</li>
 *   <li>Risk and compliance run on their own in-memory repositories (profile {@code local}).</li>
 *   <li>The payment account mock is wrapped by {@link OracleAccountValidationService}, which adds lending's
 *       ACC-44444444 seed and answers every other account with the monolith's own mock.</li>
 * </ul>
 */
@SpringBootApplication(exclude = {
        DataSourceAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        JpaRepositoriesAutoConfiguration.class,
        FlywayAutoConfiguration.class,
        KafkaAutoConfiguration.class})
@ComponentScan(
        basePackages = {
                "com.bank.parity.oracle",
                "com.bank.loan.application",
                "com.bank.loan.infrastructure",
                "com.bank.customer.application",
                "com.bank.customer.infrastructure",
                "com.bank.payment.application",
                "com.bank.payment.infrastructure",
                "com.bank.risk.infrastructure",
                "com.bank.compliance.infrastructure"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = {
                "com\\.bank\\..*\\.web\\.enhanced\\..*",
                "com\\.bank\\.payment\\.infrastructure\\.fraud\\..*",
                "com\\.bank\\.loan\\.infrastructure\\.repository\\..*",
                "com\\.bank\\.customer\\.infrastructure\\.persistence\\..*",
                "com\\.bank\\.payment\\.infrastructure\\.external\\.AccountValidationServiceAdapter"}))
public class MonolithOracleApplication {

    public static void main(String[] args) {
        SpringApplication.run(MonolithOracleApplication.class, args);
    }
}
