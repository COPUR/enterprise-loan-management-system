package com.amanahfi.payments.acceptance.support;

import com.amanahfi.payments.cbdc.CbdcAcceptanceTestApplication;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

@CucumberContextConfiguration
@SpringBootTest(
    classes = {
        CbdcAcceptanceTestApplication.class,
        CbdcCucumberSpringConfiguration.FixedClockConfig.class,
        AcceptanceScenarioContext.class,
        KafkaCloudEventsSpy.class
    },
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
public class CbdcCucumberSpringConfiguration {

    public static final Instant FIXED_INSTANT = Instant.parse("2026-12-05T10:00:00Z");

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", CbdcAcceptanceContainers.POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", CbdcAcceptanceContainers.POSTGRES::getUsername);
        registry.add("spring.datasource.password", CbdcAcceptanceContainers.POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.kafka.bootstrap-servers", CbdcAcceptanceContainers.KAFKA::getBootstrapServers);
        registry.add("spring.data.redis.host", CbdcAcceptanceContainers.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> CbdcAcceptanceContainers.REDIS.getMappedPort(6379));
    }

    @TestConfiguration
    public static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedAcceptanceClock() {
            return Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        }

        @Bean
        SecurityFilterChain cbdcAcceptanceSecurityFilterChain(HttpSecurity http) throws Exception {
            return http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
        }
    }
}
