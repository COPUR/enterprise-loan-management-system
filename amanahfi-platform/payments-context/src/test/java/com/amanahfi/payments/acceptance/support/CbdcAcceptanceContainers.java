package com.amanahfi.payments.acceptance.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

public final class CbdcAcceptanceContainers {

    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse(
        "postgres:17.11-alpine@sha256:e5d2edd28b1f8d40a0a6c0c9cdc545b19b56a0d5d88f94bc11a97d970d4700d0"
    ).asCompatibleSubstituteFor("postgres");

    private static final DockerImageName KAFKA_IMAGE = DockerImageName.parse(
        "apache/kafka:4.3.1@sha256:77e3df9054047a88b520d0cc46e16696d3b22022e1d580aeccd2632df6532837"
    ).asCompatibleSubstituteFor("apache/kafka");

    private static final DockerImageName REDIS_IMAGE = DockerImageName.parse(
        "redis:8.6.3-alpine@sha256:d146f83b1e0f02fc27c26a50cee39338c736674c5959db84363e6ae3cd9e02d2"
    );

    public static final Network CBDC_NETWORK = Network.newNetwork();

    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE)
        .withNetwork(CBDC_NETWORK)
        .withNetworkAliases("cbdc-postgres")
        .withDatabaseName("cbdc_mvp")
        .withUsername("cbdc")
        .withPassword("cbdc");

    public static final KafkaContainer KAFKA = new KafkaContainer(KAFKA_IMAGE)
        .withNetwork(CBDC_NETWORK)
        .withNetworkAliases("cbdc-kafka");

    @SuppressWarnings("resource")
    public static final GenericContainer<?> REDIS = new GenericContainer<>(REDIS_IMAGE)
        .withNetwork(CBDC_NETWORK)
        .withNetworkAliases("cbdc-redis")
        .withExposedPorts(6379);

    static {
        Startables.deepStart(POSTGRES, KAFKA, REDIS).join();
    }

    private CbdcAcceptanceContainers() {
    }

    public static boolean allRunning() {
        return POSTGRES.isRunning() && KAFKA.isRunning() && REDIS.isRunning();
    }
}
