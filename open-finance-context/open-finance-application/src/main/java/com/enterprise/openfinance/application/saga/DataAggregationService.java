package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.consent.ConsentScope;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.UUID;

public interface DataAggregationService {
    CompletableFuture<PlatformData> aggregateLoanData(CustomerId customerId, Set<ConsentScope> scopes);
    CompletableFuture<PlatformData> aggregateAmanahFiData(CustomerId customerId, Set<ConsentScope> scopes);
    CompletableFuture<PlatformData> aggregateMasrufiData(CustomerId customerId, Set<ConsentScope> scopes);
    CompletableFuture<PlatformData> aggregateExternalData(CustomerId customerId, Set<ConsentScope> scopes, ParticipantId participantId);
    
    void cleanupAggregatedData(AggregationId aggregationId);
    
    CompletableFuture<DataDeliveryResult> deliverDataToParticipant(
            EncryptedData encryptedData,
            ParticipantId participantId,
            String deliveryEndpoint,
            String deliveryMethod,
            String callbackUrl);
}

@Value
class AggregationId {
    String value;
    public static AggregationId generate() { return new AggregationId(UUID.randomUUID().toString()); }
}

@Value
@Builder
class PlatformData {
    long dataSize;
    String sourcePlatform;
}

@Value
@Builder
class AggregatedData {
    AggregationId aggregationId;
    List<PlatformData> platformDataList;
    int sourceCount;
    long dataSize;
    List<String> dataSources;
    Instant aggregatedAt;
}

@Value
class DataDeliveryResult {
    boolean success;
    String errorMessage;
    String errorCode;
    Instant deliveryTimestamp;
}
