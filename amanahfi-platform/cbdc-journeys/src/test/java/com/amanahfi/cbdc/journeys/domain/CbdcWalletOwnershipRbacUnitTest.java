package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoleClaimsMapper;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import com.amanahfi.cbdc.journeys.infrastructure.security.KeycloakRoleClaimsMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigInteger;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ELMS #160 P1: a Digital Dirham wallet is bound to exactly one owner (JWT sub) through a
 * non-shareable, immutable value object; roles come from Keycloak-compatible claims.
 */
class CbdcWalletOwnershipRbacUnitTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void walletOwnerIsAValueObjectWithEqualityByValueAndRejectsBlankSubjects() {
        CbdcWalletOwner a = CbdcWalletOwner.of("citizen-1");
        CbdcWalletOwner b = CbdcWalletOwner.of("citizen-1");
        CbdcWalletOwner c = CbdcWalletOwner.of("citizen-2");

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b).isNotEqualTo(c);
        assertThat(a.subject()).isEqualTo("citizen-1");
        assertThat(a.isSubject("citizen-1")).isTrue();
        assertThat(a.isSubject("citizen-2")).isFalse();
        assertThat(a.isSubject(null)).isFalse();
        assertThat(a.isSubject(" citizen-1 ")).as("no lenient trimming on ownership match").isFalse();

        assertThatThrownBy(() -> CbdcWalletOwner.of(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CbdcWalletOwner.of("   ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CbdcWalletOwner.of(" padded ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void walletOwnerValueObjectIsImmutable() {
        assertThat(CbdcWalletOwner.class.isRecord()).isTrue();
        assertThat(Modifier.isFinal(CbdcWalletOwner.class.getModifiers())).isTrue();
        for (Field f : CbdcWalletOwner.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                assertThat(Modifier.isFinal(f.getModifiers())).as("field %s final", f.getName()).isTrue();
            }
        }
    }

    @Test
    void ownedWalletCannotBeReassignedOrShared() throws Exception {
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("citizen-1"), "WAL-OWN-1", "LFI-FAB", null, CbdcWalletTier.TIER_3, "AED",
                BigInteger.valueOf(250_000L));

        assertThat(wallet.getOwner()).isEqualTo(CbdcWalletOwner.of("citizen-1"));
        assertThat(wallet.isOwnedBy("citizen-1")).isTrue();
        assertThat(wallet.isOwnedBy("citizen-2")).isFalse();

        Field ownerField = CbdcLedgerWallet.class.getDeclaredField("owner");
        assertThat(Modifier.isFinal(ownerField.getModifiers())).as("owner is assigned once").isTrue();
        assertThat(ownerField.getType()).isEqualTo(CbdcWalletOwner.class);

        Method[] ownerMutators = Arrays.stream(CbdcLedgerWallet.class.getMethods())
                .filter(m -> m.getName().toLowerCase().matches(".*(setowner|reassign|share|transferownership|addowner|changeowner).*"))
                .toArray(Method[]::new);
        assertThat(ownerMutators).as("no API can reassign or share a wallet").isEmpty();
    }

    @Test
    void assertOwnedByRejectsOtherCallersAndUnboundWalletsFailClosed() {
        CbdcLedgerWallet owned = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("citizen-1"), "WAL-OWN-2", "LFI-FAB", null, CbdcWalletTier.TIER_3, "AED",
                BigInteger.valueOf(250_000L));
        owned.assertOwnedBy("citizen-1");

        assertThatThrownBy(() -> owned.assertOwnedBy("rogue-9"))
                .isInstanceOfSatisfying(CbdcJourneyDeniedException.class, ex -> {
                    assertThat(ex.httpStatus()).isEqualTo(403);
                    assertThat(ex.code()).isEqualTo("wallet_ownership_violation");
                });
        assertThatThrownBy(() -> owned.assertOwnedBy(null))
                .isInstanceOf(CbdcJourneyDeniedException.class);

        CbdcLedgerWallet legacyUnbound = CbdcLedgerWallet.openAtLfi("WAL-LEGACY", "LFI-FAB", null, CbdcWalletTier.TIER_3, "AED");
        assertThat(legacyUnbound.getOwner()).isNull();
        assertThat(legacyUnbound.isOwnedBy("citizen-1")).isFalse();
        assertThatThrownBy(() -> legacyUnbound.assertOwnedBy("citizen-1"))
                .isInstanceOfSatisfying(CbdcJourneyDeniedException.class, ex -> {
                    assertThat(ex.httpStatus()).isEqualTo(403);
                    assertThat(ex.code()).isEqualTo("wallet_owner_unbound");
                });
    }

    @Test
    void keycloakRoleMapperReadsRealmAndClientRolesOnly() throws Exception {
        CbdcRoleClaimsMapper roleMapper = new KeycloakRoleClaimsMapper("amanahfi-cbdc-journeys");
        JsonNode claims = mapper.readTree("""
                {"sub":"u1",
                 "realm_access":{"roles":["wallet-owner","offline_access",42,""]},
                 "resource_access":{
                   "amanahfi-cbdc-journeys":{"roles":["cbdc-operator"]},
                   "some-other-client":{"roles":["super-admin"]}}}
                """);
        assertThat(roleMapper.rolesFrom(claims))
                .containsExactlyInAnyOrder("wallet-owner", "offline_access", "cbdc-operator")
                .doesNotContain("super-admin");

        assertThat(roleMapper.rolesFrom(mapper.readTree("{\"sub\":\"u2\"}"))).isEmpty();
        assertThat(roleMapper.rolesFrom(mapper.readTree("{\"realm_access\":\"wallet-owner\",\"resource_access\":[]}"))).isEmpty();
        assertThat(roleMapper.rolesFrom(null)).isEmpty();
        assertThat(new KeycloakRoleClaimsMapper(null).rolesFrom(claims))
                .as("without a client id only realm roles count")
                .containsExactlyInAnyOrder("wallet-owner", "offline_access");
    }

    @Test
    void roleNamesAndAuthoritiesAreStable() {
        assertThat(CbdcRoles.WALLET_OWNER).isEqualTo("wallet-owner");
        assertThat(CbdcRoles.CBDC_OPERATOR).isEqualTo("cbdc-operator");
        assertThat(CbdcRoles.authority(CbdcRoles.CBDC_OPERATOR)).isEqualTo("ROLE_cbdc-operator");
        assertThat(CbdcRoles.authority(CbdcRoles.WALLET_OWNER)).isEqualTo("ROLE_wallet-owner");
    }

    @Test
    void transferIdPolicyTrimsEdgesButRejectsInternalWhitespaceAndUnsafeCharacters() {
        assertThat(CbdcTransferIdPolicy.normalize("  T-ABC-1  ")).isEqualTo("T-ABC-1");
        assertThat(CbdcTransferIdPolicy.normalize("idem.key_01:x@y~z")).isEqualTo("idem.key_01:x@y~z");
        for (String bad : new String[]{"T ABC 1", "T\tX1", "T/../1", "T?x=1", "ab", "x".repeat(129), null, "   "}) {
            assertThatThrownBy(() -> CbdcTransferIdPolicy.normalize(bad))
                    .as("transferId <%s>", bad)
                    .isInstanceOfSatisfying(CbdcJourneyException.class, ex -> {
                        assertThat(ex.httpStatus()).isEqualTo(400);
                        assertThat(ex.code()).isEqualTo("invalid_transfer_id");
                    });
        }
    }
}
