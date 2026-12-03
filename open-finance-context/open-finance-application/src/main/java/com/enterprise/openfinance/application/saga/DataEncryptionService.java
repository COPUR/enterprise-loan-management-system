package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import lombok.Builder;
import lombok.Value;

import java.util.concurrent.CompletableFuture;
import java.util.UUID;

public interface DataEncryptionService {
    CompletableFuture<EncryptedData> encryptForParticipant(
            TransformedData transformedData,
            ParticipantId participantId,
            String encryptionMethod,
            String participantPublicKey);

    void securelyDeleteEncryptedData(EncryptionId encryptionId);
}

@Value
class EncryptionId {
    String value;
    public static EncryptionId generate() { return new EncryptionId(UUID.randomUUID().toString()); }
}

@Value
@Builder
class EncryptedData {
    EncryptionId encryptionId;
}
