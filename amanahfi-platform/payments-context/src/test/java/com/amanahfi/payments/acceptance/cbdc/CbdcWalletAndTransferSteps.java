package com.amanahfi.payments.acceptance.cbdc;

import com.amanahfi.payments.acceptance.support.AcceptanceScenarioContext;
import com.amanahfi.payments.acceptance.support.KafkaCloudEventsSpy;
import com.amanahfi.payments.acceptance.support.MoneyAmount;
import com.amanahfi.payments.acceptance.support.WalletBuilder;
import com.amanahfi.payments.cbdc.application.CbdcTraceparent;
import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.CreateWalletRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.FreezeWalletRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.TransferFundsRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.TransferStatusResponse;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.WalletBalanceResponse;
import com.amanahfi.payments.cbdc.port.out.CbdcCachePort;
import com.amanahfi.payments.cbdc.port.out.CbdcEventOutboxPort;
import com.amanahfi.payments.cbdc.port.out.CbdcWalletStorePort;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public class CbdcWalletAndTransferSteps {

    private final AcceptanceScenarioContext context;
    private final CbdcWalletStorePort walletStore;
    private final CbdcCachePort cachePort;
    private final KafkaCloudEventsSpy kafkaSpy;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    public CbdcWalletAndTransferSteps(
        AcceptanceScenarioContext context,
        CbdcWalletStorePort walletStore,
        CbdcCachePort cachePort,
        KafkaCloudEventsSpy kafkaSpy,
        ObjectMapper objectMapper,
        Clock clock
    ) {
        this.context = context;
        this.walletStore = walletStore;
        this.cachePort = cachePort;
        this.kafkaSpy = kafkaSpy;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Given("LFI {string} is an authorised Digital Dirham distributor")
    public void lfiIsAnAuthorisedDistributor(String lfiId) {
        context.setActiveLfiId(lfiId);
    }

    @When("customer {string} {opens} Digital Dirham wallet {string}")
    public void customerOpensDigitalDirhamWallet(String userId, String opensVerb, String walletId) throws Exception {
        openWallet(userId, walletId);
    }

    @When("user {string} opens a Digital Dirham wallet {string}")
    public void userOpensDigitalDirhamWalletLegacy(String userId, String walletId) throws Exception {
        openWallet(userId, walletId);
    }

    @Given("wallet {string} has a balance of {money}")
    public void walletHasABalanceOfMoney(String walletId, MoneyAmount amount) throws Exception {
        handleWalletBalance(walletId, amount.decimalAmount(), amount.currency());
    }

    @Given("wallet {string} has a balance of {string} AED")
    public void walletHasABalanceOfAedLegacy(String walletId, String expectedBalance) throws Exception {
        handleWalletBalance(walletId, expectedBalance, "AED");
    }

    @Given("{entity} {string} is in state {string}")
    public void entityIsInState(String entity, String entityId, String state) {
        assertThat(entity).isEqualTo("wallet");
        CbdcWalletStatus targetStatus = "frozen".equalsIgnoreCase(state)
            ? CbdcWalletStatus.FROZEN
            : CbdcWalletStatus.ACTIVE;
        ensureWalletInState(entityId, targetStatus);
    }

    @Given("wallet {string} is active")
    public void walletIsActiveLegacy(String walletId) {
        ensureWalletInState(walletId, CbdcWalletStatus.ACTIVE);
    }

    @Then("domain event {string} is recorded for wallet {string}")
    @Then("a domain event {string} is recorded for wallet {string}")
    public void domainEventIsRecordedForWallet(String expectedEventName, String walletId) throws Exception {
        HttpResponse<String> response = sendGet("/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/events");
        assertThat(response.statusCode()).isEqualTo(200);
        List<CbdcEventOutboxPort.RecordedEvent> recorded = objectMapper.readValue(
            response.body(),
            new TypeReference<>() {}
        );
        assertThat(recorded).anySatisfy(e -> {
            assertThat(e.aggregateId()).isEqualTo(walletId);
            assertThat(e.eventName()).isEqualTo(expectedEventName);
        });

        List<ConsumerRecord<String, String>> kafkaRecords = kafkaSpy.pollUntilCount(
            "amanahfi.cbdc.wallet.events.v1", 1, Duration.ofSeconds(10)
        );
        String expectedCeType = "DigitalDirhamFrozenEvent".equals(expectedEventName)
            ? "ae.amanahfi.cbdc.wallet.frozen.v1"
            : "ae.amanahfi.cbdc.wallet.created.v1";
        assertThat(kafkaRecords).anySatisfy(rec -> {
            assertThat(rec.key()).isEqualTo(walletId);
            assertThat(KafkaCloudEventsSpy.header(rec, "ce_type")).isEqualTo(expectedCeType);
            kafkaSpy.assertCloudEventsHeadersPresent(rec, true);
        });
    }

    @When("wallet {string} {sends} {money} to wallet {string} as transfer {string}")
    public void walletSendsMoneyToWallet(
        String fromWalletId,
        String sendsVerb,
        MoneyAmount amount,
        String toWalletId,
        String transferRef
    ) throws Exception {
        executeTransfer(fromWalletId, amount.decimalAmount(), amount.currency(), toWalletId, transferRef);
    }

    @When("wallet {string} transfers {string} AED to wallet {string} with idempotency key {string}")
    public void walletTransfersAedWithIdempotencyKeyLegacy(
        String fromWalletId,
        String decimalAmount,
        String toWalletId,
        String idempotencyKey
    ) throws Exception {
        executeTransfer(fromWalletId, decimalAmount, "AED", toWalletId, idempotencyKey);
    }

    @Then("{entity} {string} has status {string}")
    public void entityHasStatus(String entity, String entityId, String expectedStatus) throws Exception {
        assertThat(entity).isEqualTo("transfer");
        assertTransferStatus(entityId, expectedStatus);
    }

    @Then("transfer {string} reaches status {string}")
    public void transferReachesStatusLegacy(String transferId, String expectedStatus) throws Exception {
        assertTransferStatus(transferId, expectedStatus);
    }

    @When("the compliance officer {freezes} wallet {string} for reason {string}")
    public void complianceOfficerFreezesWallet(String freezesVerb, String walletId, String reason) throws Exception {
        freezeWallet(walletId, reason);
    }

    @When("compliance freezes wallet {string} with reason {string}")
    public void complianceFreezesWalletLegacy(String walletId, String reason) throws Exception {
        freezeWallet(walletId, reason);
    }

    @Then("wallet {string} cannot send money")
    public void walletCannotSendMoney(String walletId) throws Exception {
        assertFrozenTransferRejected(walletId, 409);
    }

    @Then("a transfer from wallet {string} is rejected with status {int}")
    public void transferFromWalletIsRejectedWithStatusLegacy(String walletId, int expectedStatus) throws Exception {
        assertFrozenTransferRejected(walletId, expectedStatus);
    }

    private void openWallet(String userId, String walletId) throws Exception {
        context.markActionExecuted();
        String traceparent = CbdcTraceparent.resolveOrGenerate(null);
        context.setLastTraceparent(traceparent);
        String body = objectMapper.writeValueAsString(
            new CreateWalletRequest(walletId, userId, context.getActiveLfiId())
        );
        HttpResponse<String> response = sendJson(
            "POST",
            "/api/v1/cbdc/digital-dirham/create-wallet",
            body,
            null,
            traceparent,
            context.getLastMandateId()
        );
        context.setLastStatusCode(response.statusCode());
        context.setLastResponseBody(response.body());
    }

    private void handleWalletBalance(String walletId, String expectedBalance, String currency) throws Exception {
        if (!context.isActionExecuted()) {
            WalletBuilder.aWallet()
                .clock(clock)
                .walletId(walletId)
                .ownerId("owner-" + walletId)
                .lfiId(context.getActiveLfiId())
                .balance(expectedBalance)
                .persist(walletStore, cachePort);
            return;
        }
        HttpResponse<String> response = sendGet("/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/balance");
        assertThat(response.statusCode()).isEqualTo(200);
        WalletBalanceResponse balanceDto = objectMapper.readValue(response.body(), WalletBalanceResponse.class);
        assertThat(balanceDto.walletId()).isEqualTo(walletId);
        assertThat(balanceDto.balance()).isEqualTo(expectedBalance);
        assertThat(balanceDto.currency()).isEqualTo(currency);
        assertThat(cachePort.getWallet(walletId))
            .isPresent()
            .get()
            .satisfies(cached -> assertThat(CbdcMoneyFormat.formatMinorUnits(cached.getBalanceMinor()))
                .isEqualTo(expectedBalance));
    }

    private void ensureWalletInState(String walletId, CbdcWalletStatus status) {
        if (!walletStore.existsById(walletId)) {
            WalletBuilder.aWallet()
                .clock(clock)
                .walletId(walletId)
                .ownerId("owner-" + walletId)
                .lfiId(context.getActiveLfiId())
                .balance("0.00")
                .status(status)
                .persist(walletStore, cachePort);
        }
    }

    private void executeTransfer(
        String fromWalletId,
        String decimalAmount,
        String currency,
        String toWalletId,
        String idempotencyKey
    ) throws Exception {
        context.markActionExecuted();
        context.setLastTransferId(idempotencyKey);
        String traceparent = CbdcTraceparent.resolveOrGenerate(null);
        context.setLastTraceparent(traceparent);
        String body = objectMapper.writeValueAsString(
            new TransferFundsRequest(fromWalletId, toWalletId, decimalAmount, currency)
        );
        HttpResponse<String> response = sendJson(
            "POST",
            "/api/v1/cbdc/digital-dirham/transfer",
            body,
            idempotencyKey,
            traceparent,
            context.getLastMandateId()
        );
        context.setLastStatusCode(response.statusCode());
        context.setLastResponseBody(response.body());
    }

    private void assertTransferStatus(String transferId, String expectedStatus) throws Exception {
        HttpResponse<String> response = sendGet("/api/v1/cbdc/digital-dirham/transfer/" + transferId + "/status");
        assertThat(response.statusCode()).isEqualTo(200);
        TransferStatusResponse dto = objectMapper.readValue(response.body(), TransferStatusResponse.class);
        assertThat(dto.transferId()).isEqualTo(transferId);
        assertThat(dto.status()).isEqualTo(expectedStatus);

        List<ConsumerRecord<String, String>> records = kafkaSpy.pollUntilCount(
            "amanahfi.cbdc.transfer.events.v1", 1, Duration.ofSeconds(10)
        );
        assertThat(records).anySatisfy(rec -> {
            assertThat(KafkaCloudEventsSpy.header(rec, "ce_type"))
                .isEqualTo("ae.amanahfi.cbdc.transfer.confirmed.v1");
            kafkaSpy.assertCloudEventsHeadersPresent(rec, true);
        });
    }

    private void freezeWallet(String walletId, String reason) throws Exception {
        context.markActionExecuted();
        String traceparent = CbdcTraceparent.resolveOrGenerate(null);
        context.setLastTraceparent(traceparent);
        String body = objectMapper.writeValueAsString(new FreezeWalletRequest(reason));
        HttpResponse<String> response = sendJson(
            "POST",
            "/api/v1/cbdc/digital-dirham/wallet/" + walletId + "/freeze",
            body,
            null,
            traceparent,
            context.getLastMandateId()
        );
        context.setLastStatusCode(response.statusCode());
        context.setLastResponseBody(response.body());
    }

    private void assertFrozenTransferRejected(String walletId, int expectedStatus) throws Exception {
        ensureWalletInState("W-SINK", CbdcWalletStatus.ACTIVE);
        String body = objectMapper.writeValueAsString(
            new TransferFundsRequest(walletId, "W-SINK", "10.00", "AED")
        );
        HttpResponse<String> response = sendJson(
            "POST",
            "/api/v1/cbdc/digital-dirham/transfer",
            body,
            "frozen-reject-" + UUID.randomUUID(),
            CbdcTraceparent.resolveOrGenerate(null),
            context.getLastMandateId()
        );
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        assertThat(response.body()).contains("WALLET_FROZEN");
    }

    private HttpResponse<String> sendGet(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + path))
            .header("traceparent", CbdcTraceparent.resolveOrGenerate(null))
            .GET()
            .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendJson(
        String method,
        String path,
        String jsonBody,
        String idempotencyKey,
        String traceparent,
        String mandateId
    ) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .header("traceparent", traceparent);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (mandateId != null && !mandateId.isBlank()) {
            builder.header("X-Mandate-ID", mandateId);
        }
        HttpRequest request = builder
            .method(method, HttpRequest.BodyPublishers.ofString(jsonBody))
            .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
