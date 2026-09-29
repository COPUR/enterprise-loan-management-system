package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.util.Arrays;
import java.util.Map;

class OnPersistenceModeCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Map<String, Object> attributes =
                metadata.getAnnotationAttributes(ConditionalOnPersistenceMode.class.getName());
        PersistenceMode[] accepted = (PersistenceMode[]) attributes.get("value");
        PersistenceMode mode = PersistenceMode.from(context.getEnvironment());
        String description = PersistenceMode.PROPERTY + " is " + mode + ", accepted " + Arrays.toString(accepted);
        return Arrays.asList(accepted).contains(mode)
                ? ConditionOutcome.match(description)
                : ConditionOutcome.noMatch(description);
    }
}
