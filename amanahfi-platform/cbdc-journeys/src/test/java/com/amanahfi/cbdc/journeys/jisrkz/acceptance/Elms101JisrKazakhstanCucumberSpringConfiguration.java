package com.amanahfi.cbdc.journeys.jisrkz.acceptance;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.util.Base64;

@CucumberContextConfiguration
@SpringBootTest(
        classes = CbdcJourneysApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
public class Elms101JisrKazakhstanCucumberSpringConfiguration {

    static final String EPHEMERAL_KID = "cbdc-acceptance-elms101-rs256-1";
    static final String EPHEMERAL_ISSUER = "https://auth.cbdc.amanahfi.internal";
    static final String EPHEMERAL_AUDIENCE = "amanahfi-cbdc-journeys";
    private static final KeyPair EPHEMERAL_RSA_KEYPAIR = generateRsaKeyPair();

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @DynamicPropertySource
    static void configureEmbeddedSecurity(DynamicPropertyRegistry registry) {
        String spki = Base64.getEncoder().encodeToString(EPHEMERAL_RSA_KEYPAIR.getPublic().getEncoded());
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:cbdc_journeys_elms101;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> "1");
        registry.add("amanahfi.cbdc.journeys.security.trusted-public-keys-spki." + EPHEMERAL_KID, () -> spki);
        registry.add("amanahfi.cbdc.journeys.security.expected-issuer", () -> EPHEMERAL_ISSUER);
        registry.add("amanahfi.cbdc.journeys.security.expected-audience", () -> EPHEMERAL_AUDIENCE);
        registry.add("amanahfi.cbdc.journeys.jisr-kz.enabled", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.dry-run", () -> "true");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.governance-status", () -> "SANDBOX_RATIFIED_ACTIVE");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.fx-rate-bps", () -> "1360000");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.hitl-amount-threshold-minor", () -> "1000000");
        registry.add("amanahfi.cbdc.journeys.jisr-kz.sanctioned-participants", () -> "KZ-SANCTIONED-01");
    }

    static PrivateKey ephemeralPrivateKey() {
        return EPHEMERAL_RSA_KEYPAIR.getPrivate();
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate ephemeral RSA keypair for ELMS-101 acceptance", ex);
        }
    }
}
