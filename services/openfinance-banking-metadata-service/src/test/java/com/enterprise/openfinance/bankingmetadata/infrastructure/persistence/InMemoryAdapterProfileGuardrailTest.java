package com.enterprise.openfinance.bankingmetadata.infrastructure.persistence;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

import java.util.Arrays;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class InMemoryAdapterProfileGuardrailTest {

    private static final Set<String> REQUIRED_PROFILES = Set.of("test", "local");

    @Test
    void shouldRestrictAllInMemoryAdaptersToTestAndLocalProfiles() {
        assertProfiles(InMemoryAccountMetadataReadAdapter.class);
        assertProfiles(InMemoryMetadataConsentAdapter.class);
        assertProfiles(InMemoryPartyMetadataReadAdapter.class);
        assertProfiles(InMemoryStandingOrderMetadataReadAdapter.class);
        assertProfiles(InMemoryTransactionMetadataReadAdapter.class);
    }

    private static void assertProfiles(Class<?> adapterClass) {
        Profile profile = adapterClass.getAnnotation(Profile.class);
        assertThat(profile)
                .as("Missing @Profile on %s", adapterClass.getSimpleName())
                .isNotNull();
        assertThat(Arrays.asList(profile.value()))
                .containsExactlyInAnyOrderElementsOf(REQUIRED_PROFILES);
    }
}

