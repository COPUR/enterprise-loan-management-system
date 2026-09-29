package com.enterprise.openfinance.paymentinitiation.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

import java.util.function.BooleanSupplier;

/**
 * Durability evidence gate for Testcontainers suites.
 *
 * <p>Locally, a missing Docker engine disables the suite. When {@code CI=true} the suite is
 * never skipped: a missing Docker engine fails it, so a coverage gate cannot pass while the
 * PostgreSQL proof is silently absent. Declare it before {@code @Testcontainers} and keep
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
            return ConditionEvaluationResult.enabled("Docker durability evidence required");
        }
        return ConditionEvaluationResult.disabled(
                "Docker is unavailable; skipping is allowed only outside CI"
        );
    }

    @Override
    public void beforeAll(ExtensionContext context) {
        if (ci.getAsBoolean() && !dockerAvailable.getAsBoolean()) {
            throw new IllegalStateException(
                    "CI=true requires Docker: Testcontainers durability evidence must not be skipped"
            );
        }
    }
}
