package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.CbdcJourneysApplication;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletFundingResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcDepositAccountEntity;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcJourneyMandateEntity;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcLedgerEntryEntity;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFundRateLimiter;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcTierLimitsProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.yaml.snakeyaml.Yaml;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcJourneysContractsAndUnitTest {

    private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");

    @Test
    @SuppressWarnings("unchecked")
    void shouldSatisfyOpenApi31AsyncApi30AndInRepoManifest() throws Exception {
        Path base = Path.of("contracts").toAbsolutePath();
        if (!Files.exists(base)) {
            base = Path.of("amanahfi-platform/cbdc-journeys/contracts").toAbsolutePath();
        }
        String openapiRaw = Files.readString(base.resolve("cbdc-journeys-openapi.yaml"));
        assertThat(openapiRaw).doesNotContain("nullable:");
        Map<String, Object> openapi = new Yaml().load(openapiRaw);
        assertThat(openapi.get("openapi")).isEqualTo("3.1.0");
        assertThat(openapi.get("jsonSchemaDialect")).isEqualTo("https://json-schema.org/draft/2020-12/schema");
        assertThat(openapi.get("servers")).isNotNull();
        Map<String, Object> info = (Map<String, Object>) openapi.get("info");
        assertThat(info.get("license")).isNotNull();

        Map<String, Object> schemas = (Map<String, Object>) ((Map<String, Object>) openapi.get("components")).get("schemas");
        for (Map.Entry<String, Object> entry : schemas.entrySet()) {
            Map<String, Object> schema = (Map<String, Object>) entry.getValue();
            if ("object".equals(schema.get("type"))) {
                assertThat(schema.get("additionalProperties"))
                        .as("OpenAPI schema %s additionalProperties", entry.getKey())
                        .isEqualTo(Boolean.FALSE);
            }
        }
        Map<String, Object> resolveReq = (Map<String, Object>) schemas.get("ResolveHitlRequest");
        assertThat(((Map<String, Object>) resolveReq.get("properties"))).doesNotContainKey("approverId");

        Map<String, Object> paths = (Map<String, Object>) openapi.get("paths");
        for (String jPath : List.of(
                "/api/v1/cbdc/journeys/cb-j1/onboarding-funding",
                "/api/v1/cbdc/journeys/cb-j2/pay",
                "/api/v1/cbdc/journeys/cb-j3/disbursements",
                "/api/v1/cbdc/journeys/cb-j4/cross-border-pvp",
                "/api/v1/cbdc/journeys/wallets/{walletId}/fund")) {
            Map<String, Object> postOp = (Map<String, Object>) ((Map<String, Object>) paths.get(jPath)).get("post");
            Map<String, Object> responses = (Map<String, Object>) postOp.get("responses");
            assertThat(responses).as("404 response documented on %s", jPath).containsKey("404");
        }
        assertThat(paths).containsKeys(
                "/api/v1/cbdc/journeys/config/tier-limits",
                "/api/v1/cbdc/journeys/deposits",
                "/api/v1/cbdc/journeys/deposits/{depositAccountId}",
                "/api/v1/cbdc/journeys/wallets/{walletId}/fund",
                "/api/v1/cbdc/journeys/wallets/{walletId}/ledger",
                "/api/v1/cbdc/journeys/wallets/{walletId}/incoming-transfers",
                "/api/v1/cbdc/journeys/wallets/{walletId}/freeze-decisions",
                "/api/v1/cbdc/journeys/wallets/{walletId}/sweep-ledger",
                "/api/v1/cbdc/journeys/outbox",
                "/api/v1/cbdc/digital-dirham/transfer",
                "/api/v1/cbdc/digital-dirham/transfer/{transferId}/status",
                "/api/v1/cbdc/digital-dirham/wallet/{walletId}/freeze",
                "/api/v1/cbdc/digital-dirham/wallet/{walletId}/unfreeze",
                "/api/v1/cbdc/digital-dirham/merchant-qr",
                "/api/v1/cbdc/digital-dirham/merchant-qr/{qrId}",
                "/api/v1/cbdc/digital-dirham/merchant-qr/pay",
                "/api/v1/cbdc/digital-dirham/offline/devices",
                "/api/v1/cbdc/digital-dirham/offline/provision",
                "/api/v1/cbdc/digital-dirham/offline/reconcile",
                "/api/v1/cbdc/digital-dirham/programmable/escrows",
                "/api/v1/cbdc/digital-dirham/programmable/escrows/{escrowId}/release",
                "/api/v1/cbdc/digital-dirham/programmable/escrows/{escrowId}/refund",
                "/api/v1/cbdc/digital-dirham/g2p/disburse",
                "/api/v1/cbdc/digital-dirham/mbridge/fx-quotes",
                "/api/v1/cbdc/digital-dirham/mbridge/pvp/settle",
                "/api/v1/cbdc/digital-dirham/tokenised-deposits/convert",
                "/api/v1/cbdc/digital-dirham/dvp/settle",
                "/api/v1/cbdc/digital-dirham/tourist-wallets",
                "/api/v1/cbdc/digital-dirham/tourist-wallets/{walletId}/defund-exit",
                "/api/v1/cbdc/digital-dirham/privacy/pseudonymous-pay",
                "/api/v1/cbdc/digital-dirham/privacy/audit/{transferId}",
                "/api/v1/cbdc/digital-dirham/interbank/settle",
                "/api/v1/cbdc/digital-dirham/supervisory/observer-report",
                "/api/v1/cbdc/digital-dirham/supervisory/summary",
                "/api/v1/cbdc/digital-dirham/sharia/screen-transfer",
                "/api/v1/cbdc/digital-dirham/sharia/classifications/{walletId}"
        );
        Map<String, Object> mandateProps = (Map<String, Object>) ((Map<String, Object>) schemas.get("CreateJourneyMandateRequest")).get("properties");
        Map<String, Object> allowedJourneysItems = (Map<String, Object>) ((Map<String, Object>) mandateProps.get("allowedJourneys")).get("items");
        assertThat((List<String>) allowedJourneysItems.get("enum")).contains("CB-J3-SWEEP", "CB-J4-P2P");

        Map<String, Object> ledgerEntryProps = (Map<String, Object>) ((Map<String, Object>) schemas.get("LedgerEntryResponse")).get("properties");
        assertThat((List<String>) ((Map<String, Object>) ledgerEntryProps.get("entryType")).get("enum"))
                .contains("DEPOSIT_DEBIT", "CBDC_WALLET_CREDIT", "INCOMING_TRANSFER_CREDIT", "SWEEP_WALLET_DEBIT", "SWEEP_DEPOSIT_CREDIT", "P2P_DEBIT", "P2P_CREDIT", "MERCHANT_QR_DEBIT", "MERCHANT_QR_CREDIT", "OFFLINE_PROVISION_DEBIT", "OFFLINE_RECONCILE_DEBIT", "OFFLINE_RECONCILE_CREDIT", "ESCROW_LOCK_DEBIT", "ESCROW_RELEASE_CREDIT", "ESCROW_REFUND_CREDIT", "G2P_PAYROLL_DEBIT", "G2P_PAYROLL_CREDIT", "MBRIDGE_PVP_DEBIT", "TOK_DEP_MINT_DEBIT", "TOK_DEP_REDEEM_CREDIT", "DVP_CASH_DEBIT", "DVP_CASH_CREDIT", "TOURIST_EXIT_DEFUND_DEBIT", "CEBM_INTERBANK_DEBIT", "CEBM_INTERBANK_CREDIT", "SHARIA_COMPLIANT_DEBIT", "SHARIA_COMPLIANT_CREDIT");
        assertThat(((Map<String, Object>) ledgerEntryProps.get("depositAccountId")).get("type"))
                .isEqualTo(List.of("string", "null"));

        Map<String, Object> auditDecisionProps = (Map<String, Object>) ((Map<String, Object>) schemas.get("AuditDecisionResponse")).get("properties");
        assertThat(((Map<String, Object>) auditDecisionProps.get("mandateId")).get("type"))
                .isEqualTo(List.of("string", "null"));

        String asyncRaw = Files.readString(base.resolve("cbdc-journeys-asyncapi.yaml"));
        Map<String, Object> asyncapi = new Yaml().load(asyncRaw);
        assertThat(asyncapi.get("asyncapi")).isEqualTo("3.0.0");
        Map<String, Object> asyncSchemas = (Map<String, Object>) ((Map<String, Object>) asyncapi.get("components")).get("schemas");
        for (Map.Entry<String, Object> entry : asyncSchemas.entrySet()) {
            Map<String, Object> schema = (Map<String, Object>) entry.getValue();
            assertThat(schema.get("additionalProperties"))
                    .as("AsyncAPI schema %s additionalProperties", entry.getKey())
                    .isEqualTo(Boolean.FALSE);
        }
        Map<String, Object> auditPayloadProps = (Map<String, Object>) ((Map<String, Object>) asyncSchemas.get("JourneyAuditPayload")).get("properties");
        assertThat((List<String>) ((Map<String, Object>) auditPayloadProps.get("journeyCode")).get("enum"))
                .contains("CB-J3-SWEEP", "CB-J4-P2P", "CB-05", "CB-06", "CB-07", "CB-08", "CB-09", "CB-10", "CB-11", "CB-13", "CB-14", "CB-15", "CB-16", "CB-17", "COMPLIANCE");
        assertThat((List<String>) ((Map<String, Object>) auditPayloadProps.get("decision")).get("enum"))
                .contains("FREEZE", "UNFREEZE", "KYC_PASSED", "KYC_FAILED");
        assertThat(asyncSchemas).containsKeys("DigitalDirhamTransactionConfirmedPayload", "MerchantPaymentSettledPayload", "OfflineTxSyncedPayload", "ConditionalPaymentReleasedPayload", "G2PDisbursedPayload", "CrossBorderSettledPayload", "TokenisedDepositMintedPayload", "TokenisedDepositRedeemedPayload", "DvPSettledPayload", "TouristWalletCreatedPayload", "TouristWalletDefundedPayload", "PrivacyPaymentSettledPayload", "InterbankCebmSettledPayload", "SupervisoryObserverReportedPayload", "ShariaTransferSettledPayload");
        Map<String, Object> asyncMessages = (Map<String, Object>) ((Map<String, Object>) asyncapi.get("components")).get("messages");
        Map<String, Object> asyncChannels = (Map<String, Object>) asyncapi.get("channels");
        for (Map.Entry<String, Object> chEntry : asyncChannels.entrySet()) {
            Map<String, Object> chMsgs = (Map<String, Object>) ((Map<String, Object>) chEntry.getValue()).get("messages");
            for (Map.Entry<String, Object> mEntry : chMsgs.entrySet()) {
                String ref = (String) ((Map<String, Object>) mEntry.getValue()).get("$ref");
                assertThat(ref).startsWith("#/components/messages/");
                String msgName = ref.substring("#/components/messages/".length());
                assertThat(asyncMessages).as("AsyncAPI channel %s message ref %s", chEntry.getKey(), msgName).containsKey(msgName);
                Map<String, Object> msgDef = (Map<String, Object>) asyncMessages.get(msgName);
                String payloadRef = (String) ((Map<String, Object>) msgDef.get("payload")).get("$ref");
                assertThat(payloadRef).startsWith("#/components/schemas/");
                assertThat(asyncSchemas).containsKey(payloadRef.substring("#/components/schemas/".length()));
            }
        }

        Path manifestPath = base.getParent().resolve("api-manifest.yaml");
        Map<String, Object> manifest = new Yaml().load(Files.readString(manifestPath));
        Map<String, Object> meta = (Map<String, Object>) manifest.get("metadata");
        assertThat(meta.get("family")).isEqualTo("CBDC");
        assertThat(meta.get("registeredExternally")).isEqualTo(false);
        Map<String, Object> spec = (Map<String, Object>) manifest.get("spec");
        assertThat((List<String>) spec.get("journeys")).contains("CB-J4-P2P", "CB-05", "CB-06", "CB-07", "CB-08", "CB-09", "CB-10", "CB-11", "CB-13", "CB-14", "CB-15", "CB-16", "CB-17");
    }

    @Test
    void shouldEnforceTraceparentHitlDualControlTimeoutAndVerifierFailClosed() throws Exception {
        String generated = CbdcTraceparentSupport.generate();
        assertThat(generated).matches("^00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-01$");
        assertThat(CbdcTraceparentSupport.normalizeOrGenerate(null)).matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$");

        assertThatThrownBy(() -> CbdcTraceparentSupport.normalizeOrGenerate("00-" + "0".repeat(32) + "-" + "0".repeat(16) + "-01"))
                .hasMessageContaining("traceparent");

        CbdcJourneyMandate mandate = new CbdcJourneyMandate(
                "m-1", "agent-1", "w-1", CbdcJourneyMandate.Status.ACTIVE, "AED",
                BigInteger.valueOf(1000), BigInteger.valueOf(5000), BigInteger.ZERO, LocalDate.of(2026, 12, 5),
                BigInteger.valueOf(500), Set.of(CbdcJourneyCode.CB_J1, CbdcJourneyCode.CB_J2),
                Set.of("MERCH-1", "ACME, LLC"), Set.of("DOMESTIC"), NOW.plusSeconds(3600), null, null, 0L
        );
        mandate.assertOwnedBy("agent-1");
        mandate.assertWalletMatches("w-1");
        mandate.assertCurrencyMatches("AED");
        assertThatThrownBy(() -> mandate.assertOwnedBy("other-agent"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThatThrownBy(() -> mandate.assertWalletMatches("other-wallet"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThatThrownBy(() -> mandate.assertCurrencyMatches("USD"))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        assertThat(CbdcJourneyMandateEntity.fromDomain(mandate).toDomain().getAllowedCounterparties())
                .containsExactlyInAnyOrder("MERCH-1", "ACME, LLC");

        mandate.assertUsable(CbdcJourneyCode.CB_J2, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW);
        assertThatThrownBy(() -> mandate.assertUsable(CbdcJourneyCode.CB_J4, "MERCH-1", "DOMESTIC", BigInteger.valueOf(200), NOW))
                .isInstanceOf(CbdcJourneyDeniedException.class);
        mandate.revoke("Done", NOW);
        assertThatThrownBy(() -> mandate.revoke("Again", NOW.plusSeconds(5)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("already revoked");

        String fp1 = CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J4, "m-1", "w-1", "target", "100", "AED", "fx=19500");
        String fp2 = CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J4, "m-1", "w-1", "target", "100", "AED", "fx=20000");
        assertThat(fp1).isNotEqualTo(fp2);

        CbdcHitlApproval approval = new CbdcHitlApproval(
                "h-1", CbdcJourneyCode.CB_J3, "m-1",
                CbdcHitlApproval.fingerprint(CbdcJourneyCode.CB_J3, "m-1", "w-1", "target", "100", "AED"),
                CbdcHitlApproval.Status.PENDING, "agent-1", null, null, false, NOW.plusSeconds(60), 0L
        );
        assertThatThrownBy(() -> approval.resolve("agent-1", true, "self approve", NOW))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("Dual-control");
        assertThatThrownBy(() -> approval.resolve("approver-2", true, "late", NOW.plusSeconds(61)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("timed out");

        ObjectMapper mapper = new ObjectMapper();
        CbdcFapi2JwtDpopVerifier verifier = new CbdcFapi2JwtDpopVerifier(
                new CbdcFapi2SecurityProperties(),
                mapper,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/cbdc/journeys/audit");
        assertThatThrownBy(() -> verifier.verify(req))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("fail-closed");

        // Blank expectedIssuer/expectedAudience with SPKI configured must also fail closed
        KeyPairGenerator rsaGen = KeyPairGenerator.getInstance("RSA");
        rsaGen.initialize(2048);
        KeyPair rsa = rsaGen.generateKeyPair();
        CbdcFapi2SecurityProperties noIssProps = new CbdcFapi2SecurityProperties();
        noIssProps.setTrustedPublicKeysSpki(Map.of("k1", Base64.getEncoder().encodeToString(rsa.getPublic().getEncoded())));
        CbdcFapi2JwtDpopVerifier noIssVerifier = new CbdcFapi2JwtDpopVerifier(noIssProps, mapper, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> noIssVerifier.verify(req))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("fail-closed");

        // Signed JWT missing sub claim must fail closed
        KeyPairGenerator ecGen = KeyPairGenerator.getInstance("EC");
        ecGen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        KeyPair ec = ecGen.generateKeyPair();
        ECPublicKey ecPub = (ECPublicKey) ec.getPublic();
        byte[] xBytes = ecPub.getW().getAffineX().toByteArray();
        byte[] yBytes = ecPub.getW().getAffineY().toByteArray();
        byte[] x32 = new byte[32];
        byte[] y32 = new byte[32];
        System.arraycopy(xBytes, Math.max(0, xBytes.length - 32), x32, Math.max(0, 32 - xBytes.length), Math.min(32, xBytes.length));
        System.arraycopy(yBytes, Math.max(0, yBytes.length - 32), y32, Math.max(0, 32 - yBytes.length), Math.min(32, yBytes.length));
        Map<String, Object> jwk = Map.of("kty", "EC", "crv", "P-256",
                "x", Base64.getUrlEncoder().withoutPadding().encodeToString(x32),
                "y", Base64.getUrlEncoder().withoutPadding().encodeToString(y32));
        String jkt = CbdcFapi2JwtDpopVerifier.computeRfc7638Thumbprint(mapper.valueToTree(jwk));

        String jwtHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"RS256\",\"kid\":\"k1\"}".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> missingSubClaims = new LinkedHashMap<>();
        missingSubClaims.put("iss", "https://auth.example");
        missingSubClaims.put("aud", "cbdc");
        missingSubClaims.put("exp", NOW.plusSeconds(300).getEpochSecond());
        missingSubClaims.put("scope", "cbdc:journey.read");
        missingSubClaims.put("cnf", Map.of("jkt", jkt));
        String jwtPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(missingSubClaims));
        Signature rsaSig = Signature.getInstance("SHA256withRSA");
        rsaSig.initSign(rsa.getPrivate());
        rsaSig.update((jwtHeader + "." + jwtPayload).getBytes(StandardCharsets.US_ASCII));
        String jwt = jwtHeader + "." + jwtPayload + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(rsaSig.sign());

        String dpopHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", jwk)));
        byte[] ath = MessageDigest.getInstance("SHA-256").digest(jwt.getBytes(StandardCharsets.US_ASCII));
        String dpopPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(Map.of(
                "jti", UUID.randomUUID().toString(),
                "htm", "GET",
                "htu", "http://localhost/api/v1/cbdc/journeys/audit",
                "iat", NOW.getEpochSecond(),
                "ath", Base64.getUrlEncoder().withoutPadding().encodeToString(ath))));
        Signature ecSig = Signature.getInstance("SHA256withECDSA");
        ecSig.initSign(ec.getPrivate());
        ecSig.update((dpopHeader + "." + dpopPayload).getBytes(StandardCharsets.US_ASCII));
        String dpop = dpopHeader + "." + dpopPayload + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(ecSig.sign());

        CbdcFapi2SecurityProperties fullProps = new CbdcFapi2SecurityProperties();
        fullProps.setTrustedPublicKeysSpki(noIssProps.getTrustedPublicKeysSpki());
        fullProps.setExpectedIssuer("https://auth.example");
        fullProps.setExpectedAudience("cbdc");
        CbdcFapi2JwtDpopVerifier fullVerifier = new CbdcFapi2JwtDpopVerifier(fullProps, mapper, Clock.fixed(NOW, ZoneOffset.UTC));

        MockHttpServletRequest missingSubReq = new MockHttpServletRequest("GET", "/api/v1/cbdc/journeys/audit");
        missingSubReq.setServerName("localhost");
        missingSubReq.setServerPort(80);
        missingSubReq.addHeader("X-FAPI-Interaction-ID", UUID.randomUUID().toString());
        missingSubReq.addHeader("Authorization", "DPoP " + jwt);
        missingSubReq.addHeader("DPoP", dpop);
        assertThatThrownBy(() -> fullVerifier.verify(missingSubReq))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("missing sub");

        assertThat(new CbdcJourneysApplication().cbdcJourneysKafkaTemplate("localhost:9092")).isNotNull();
    }

    @Test
    void shouldEnforceDepositAccountLedgerInvariantsTierLimitsConfigAndRateLimiter() {
        CbdcDepositAccount dep = CbdcDepositAccount.open("DEP-UNIT-1", "LFI-FAB", "aed", BigInteger.valueOf(50000));
        assertThat(dep.getCurrency()).isEqualTo("AED");
        dep.credit(BigInteger.valueOf(10000));
        assertThat(dep.getBalanceMinor()).isEqualTo(BigInteger.valueOf(60000));
        dep.debit(BigInteger.valueOf(20000));
        assertThat(dep.getBalanceMinor()).isEqualTo(BigInteger.valueOf(40000));
        assertThat(dep.getDebitCount()).isEqualTo(1L);
        assertThatThrownBy(() -> dep.assertCurrency("USD"))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("currency");
        assertThatThrownBy(() -> dep.debit(BigInteger.valueOf(50000)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("Insufficient");
        assertThatThrownBy(() -> dep.debit(BigInteger.ZERO))
                .isInstanceOf(CbdcJourneyException.class);
        assertThatThrownBy(() -> dep.credit(BigInteger.ZERO))
                .isInstanceOf(CbdcJourneyException.class);
        assertThatThrownBy(() -> CbdcDepositAccount.open("", "LFI-FAB", "AED", BigInteger.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CbdcDepositAccount.open("DEP-2", "", "AED", BigInteger.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CbdcDepositAccount.open("DEP-2", "LFI-FAB", "AED", BigInteger.valueOf(-1)))
                .isInstanceOf(IllegalArgumentException.class);

        CbdcDepositAccount depRoundTrip = CbdcDepositAccountEntity.fromDomain(dep).toDomain();
        assertThat(depRoundTrip.getDepositAccountId()).isEqualTo("DEP-UNIT-1");
        assertThat(depRoundTrip.getDebitCount()).isEqualTo(1L);

        CbdcLedgerWallet wallet = CbdcLedgerWallet.openAtLfi("WAL-UNIT-1", "LFI-FAB", "DEP-UNIT-1", CbdcWalletTier.TIER_1, "AED");
        wallet.creditStrictWithinHoldingLimit(BigInteger.valueOf(30000), BigInteger.valueOf(50000));
        assertThat(wallet.getBalanceMinor()).isEqualTo(BigInteger.valueOf(30000));
        assertThatThrownBy(() -> wallet.creditStrictWithinHoldingLimit(BigInteger.valueOf(20001), BigInteger.valueOf(50000)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("holding limit");
        assertThat(wallet.getBalanceMinor()).isEqualTo(BigInteger.valueOf(30000));

        CbdcLedgerEntry entry = new CbdcLedgerEntry(
                "ent-1", "exec-1", CbdcLedgerEntry.EntryType.CBDC_WALLET_CREDIT,
                "WAL-UNIT-1", "DEP-UNIT-1", BigInteger.valueOf(30000), "AED",
                BigInteger.valueOf(30000), "00-11111111111111111111111111111111-1111111111111111-01", NOW
        );
        assertThat(CbdcLedgerEntryEntity.fromDomain(entry).toDomain()).isEqualTo(entry);

        CbdcWalletFundingResult fundingResult = new CbdcWalletFundingResult(
                "exec-1", CbdcJourneyCode.CB_J2_FUND, "COMPLETED", "WAL-UNIT-1", "DEP-UNIT-1",
                "mandate-1", BigInteger.TEN, BigInteger.TEN, BigInteger.TEN, BigInteger.TEN,
                "AED", "aud-1", "00-11111111111111111111111111111111-1111111111111111-01", false, NOW
        );
        assertThat(fundingResult.asReplay().idempotentReplay()).isTrue();

        CbdcTierLimitsProperties props = new CbdcTierLimitsProperties();
        CbdcTierLimitsProperties.TierLimit customTier1 = new CbdcTierLimitsProperties.TierLimit();
        customTier1.setMaxHoldingMinor(BigInteger.valueOf(75000));
        customTier1.setPerTxCapMinor(BigInteger.valueOf(15000));
        customTier1.setDailyCapMinor(BigInteger.valueOf(30000));
        customTier1.setOfflineCapMinor(BigInteger.valueOf(7000));
        props.setTiers(Map.of(CbdcWalletTier.TIER_1, customTier1));
        assertThat(props.limitFor(CbdcWalletTier.TIER_1).getMaxHoldingMinor()).isEqualTo(BigInteger.valueOf(75000));
        assertThat(props.limitFor(CbdcWalletTier.TIER_2).getMaxHoldingMinor()).isEqualTo(CbdcWalletTier.TIER_2.maxHoldingMinor());

        CbdcFundRateLimiter limiter = new CbdcFundRateLimiter(2, 100, Clock.fixed(NOW, ZoneOffset.UTC));
        limiter.checkAndConsume("user-1", "wal-1");
        limiter.checkAndConsume("user-1", "wal-1");
        assertThatThrownBy(() -> limiter.checkAndConsume("user-1", "wal-1"))
                .isInstanceOf(CbdcJourneyException.class)
                .hasMessageContaining("rate limit");

        // MVP-3 domain invariants: incoming sweep, unlinked refusal, freeze/unfreeze
        CbdcLedgerWallet linkedWallet = CbdcLedgerWallet.openAtLfi(
                "WAL-SWP-1", "LFI-FAB", "DEP-SWP-1", CbdcWalletTier.TIER_3, "AED");
        assertThat(linkedWallet.hasLinkedDepositAccount()).isTrue();
        assertThat(linkedWallet.receiveIncomingWithSweep(BigInteger.valueOf(4_950_000L), BigInteger.valueOf(5_000_000L)))
                .isEqualByComparingTo(BigInteger.ZERO);
        assertThat(linkedWallet.receiveIncomingWithSweep(BigInteger.valueOf(100_000L), BigInteger.valueOf(5_000_000L)))
                .isEqualByComparingTo(BigInteger.valueOf(50_000L));
        assertThat(linkedWallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(5_000_000L));
        assertThat(linkedWallet.getDepositSweptMinor()).isEqualByComparingTo(BigInteger.valueOf(50_000L));

        CbdcLedgerWallet unlinkedWallet = CbdcLedgerWallet.openAtLfi(
                "WAL-UNL-1", "LFI-FAB", null, CbdcWalletTier.TIER_3, "AED");
        assertThat(unlinkedWallet.hasLinkedDepositAccount()).isFalse();
        assertThatThrownBy(() -> unlinkedWallet.receiveIncomingWithSweep(BigInteger.valueOf(5_000_001L), BigInteger.valueOf(5_000_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("no linked deposit account");
        assertThat(unlinkedWallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.ZERO);

        assertThatThrownBy(() -> unlinkedWallet.unfreeze("NOT_FROZEN"))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("not frozen");
        unlinkedWallet.freeze("AML_CHECK");
        assertThat(unlinkedWallet.isFrozen()).isTrue();
        assertThatThrownBy(() -> unlinkedWallet.assertActiveForP2p("source"))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting(ex -> ((CbdcJourneyDeniedException) ex).httpStatus())
                .isEqualTo(409);
        unlinkedWallet.unfreeze("CLEARED");
        assertThat(unlinkedWallet.isFrozen()).isFalse();
        unlinkedWallet.assertActiveForP2p("source");
    }
}
