package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentScope;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import lombok.Builder;
import lombok.Value;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.UUID;

public interface DataTransformationService {
    CompletableFuture<TransformedData> transformForParticipant(
            AggregatedData aggregatedData,
            ParticipantId participantId,
            Set<ConsentScope> requestedScopes,
            String dataFormat,
            String complianceRequirements);

    void cleanupTransformedData(TransformationId transformationId);
}

@Value
class TransformationId {
    String value;
    public static TransformationId generate() { return new TransformationId(UUID.randomUUID().toString()); }
}

@Value
@Builder
class TransformedData {
    TransformationId transformationId;
}
