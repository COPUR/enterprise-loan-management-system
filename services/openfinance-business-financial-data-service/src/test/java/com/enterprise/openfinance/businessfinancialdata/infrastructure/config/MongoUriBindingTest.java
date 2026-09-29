package com.enterprise.openfinance.businessfinancialdata.infrastructure.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deployment sets the read-model location only through {@code OPENFINANCE_BFD_MONGODB_URI} (DEPLOY § 13), and the
 * read model is the authoritative fallback for every cache miss (HLD § 6.5, § 15.3). This test resolves the packaged
 * {@code application.yml} with that variable and no Spring key, so a key that Spring Boot 4 no longer binds (such as
 * {@code spring.data.mongodb.uri}) makes the client fall back to {@code localhost} and fails here, without Docker.
 */
@Tag("integration")
@SpringBootTest(
        classes = MongoUriBindingTest.MongoOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "OPENFINANCE_BFD_MONGODB_URI=mongodb://bfd-read-model.invalid:27017/bfd_binding_probe"
)
class MongoUriBindingTest {

    @Autowired
    private MongoConnectionDetails connectionDetails;

    @Test
    void shouldConnectTheMongoClientToTheUriFromTheEnvironmentVariable() {
        assertThat(connectionDetails.getConnectionString().getConnectionString())
                .isEqualTo("mongodb://bfd-read-model.invalid:27017/bfd_binding_probe");
        assertThat(connectionDetails.getConnectionString().getDatabase()).isEqualTo("bfd_binding_probe");
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(MongoAutoConfiguration.class)
    static class MongoOnly {
    }
}
