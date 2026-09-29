package com.enterprise.openfinance.businessfinancialdata.infrastructure.integration;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

import java.util.function.BooleanSupplier;

/**
 * Evidence gate for the Redis and MongoDB container suites (XD-17, UAE-C32; HLD § 23.1; DDD principles § 10).
 *
 * <p>Locally, a Docker engine that Testcontainers cannot reach disables the suite. When {@code CI=true} the suite is
 * never skipped: an unreachable engine fails it, so {@code check} cannot pass while the real-Redis evidence is silently
 * absent. "Unreachable" is Testcontainers' own view, which also covers an engine that {@code docker info} reaches but
 * whose API version the client cannot use. Declare it before {@code @Testcontainers} and keep
 * {@code disabledWithoutDocker} at its default ({@code false}).
 */
public final class RequireDockerInCi implements ExecutionCondition, BeforeAllCallback {

    private final BooleanSupplier ci;
    private final BooleanSupplier dockerAvailable;

    public RequireDockerInCi() {
        this(
                () -> "true".equalsIgnoreCase(System.getenv("CI")),
                () -> DockerClientFactory.instance().isDockerAvailable()
        );
    }

    RequireDockerInCi(BooleanSupplier ci, BooleanSupplier dockerAvailable) {
        this.ci = ci;
        this.dockerAvailable = dockerAvailable;
    }

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        if (ci.getAsBoolean() || dockerAvailable.getAsBoolean()) {
            return ConditionEvaluationResult.enabled("Docker container evidence required");
        }
        return ConditionEvaluationResult.disabled("Docker is unavailable; skipping is allowed only outside CI");
    }

    @Override
    public void beforeAll(ExtensionContext context) {
        if (ci.getAsBoolean() && !dockerAvailable.getAsBoolean()) {
            throw new IllegalStateException(
                    "CI=true requires Docker: the Testcontainers container evidence must not be skipped");
        }
    }
}
