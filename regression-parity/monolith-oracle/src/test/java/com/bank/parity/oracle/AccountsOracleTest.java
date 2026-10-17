package com.bank.parity.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The oracle drives the AmanahFi accounts aggregate of the monolith ({@code com.amanahfi.accounts.domain.account.Account},
 * which has no HTTP surface) through the thin adapter in {@code com.bank.parity.oracle.accounts}: the monolith's own
 * {@code create}, {@code deposit}, {@code withdraw}, {@code freeze} and {@code unfreeze}, its own {@code Money} (scale 2),
 * and its own exceptions, left unmapped (500) like the other contexts' domain errors.
 */
class AccountsOracleTest {

    // decimals are read exactly, scale included, as the harness reads them (ADR-029 section 2.3)
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();
    private static OracleFixture fixture;
    private static ConfigurableApplicationContext oracle;
    private static String base;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() {
        fixture = new OracleFixture();
        oracle = fixture.startOracle();
        base = OracleFixture.baseUrl(oracle);
    }

    @AfterAll
    static void stop() {
        oracle.close();
        fixture.close();
    }

    private HttpResponse<String> call(String method, String path, String actor, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
        fixture.issuer.tokenFor(actor, Map.of(), "monolith").ifPresent(t -> b.header("Authorization", "Bearer " + t));
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String open(String customerId, String type) throws Exception {
        HttpResponse<String> res = call("POST", "/api/v1/accounts", "banker",
                "{\"customerId\":\"" + customerId + "\",\"accountType\":\"" + type + "\",\"currency\":\"AED\"}");
        assertThat(res.statusCode()).as(res.body()).isEqualTo(201);
        return MAPPER.readTree(res.body()).get("accountId").asText();
    }

    private HttpResponse<String> post(String actor, String reference, String line1Account, String side1,
                                      String line2Account, String side2, String amount) throws Exception {
        return call("POST", "/api/v1/journal-entries", actor,
                "{\"reference\":\"" + reference + "\",\"currency\":\"AED\",\"narrative\":\"test\",\"lines\":["
                        + "{\"accountId\":\"" + line1Account + "\",\"side\":\"" + side1 + "\",\"amount\":" + amount + "},"
                        + "{\"accountId\":\"" + line2Account + "\",\"side\":\"" + side2 + "\",\"amount\":" + amount + "}]}");
    }

    @Test
    void opensAnAccountWithTheMonolithsAggregate() throws Exception {
        HttpResponse<String> res = call("POST", "/api/v1/accounts", "banker",
                "{\"customerId\":\"CUST-12345678\",\"accountType\":\"CURRENT\",\"currency\":\"AED\",\"islamicCompliant\":true}");

        assertThat(res.statusCode()).as(res.body()).isEqualTo(201);
        JsonNode account = MAPPER.readTree(res.body());
        // Account.generateAccountId(): "ACC-" + 8 upper-case hex characters
        assertThat(account.get("accountId").asText()).matches("ACC-[0-9A-F]{8}");
        assertThat(account.get("customerId").asText()).isEqualTo("CUST-12345678");
        assertThat(account.get("accountType").asText()).isEqualTo("CURRENT");
        assertThat(account.get("currency").asText()).isEqualTo("AED");
        assertThat(account.get("status").asText()).isEqualTo("ACTIVE");
        // the monolith's Money keeps scale 2
        assertThat(account.get("balance").decimalValue().toPlainString()).isEqualTo("0.00");
        assertThat(account.get("islamicCompliant").asBoolean()).isTrue();
        assertThat(account.get("cbdcEnabled").asBoolean()).isFalse();
    }

    @Test
    void movesMoneyThroughTheMonolithsDepositAndWithdraw() throws Exception {
        String account = open("CUST-12345678", "CURRENT");
        String clearing = open("", "INTERNAL");

        HttpResponse<String> credit = post("svc_payment", "AC-T1", account, "CREDIT", clearing, "DEBIT", "1000.00");
        HttpResponse<String> debit = post("svc_payment", "AC-T2", account, "DEBIT", clearing, "CREDIT", "250.50");
        HttpResponse<String> read = call("GET", "/api/v1/accounts/" + account, "banker", null);
        HttpResponse<String> overdraw = post("svc_payment", "AC-T3", account, "DEBIT", clearing, "CREDIT", "749.51");
        HttpResponse<String> exact = post("svc_payment", "AC-T4", account, "DEBIT", clearing, "CREDIT", "749.50");
        HttpResponse<String> emptied = call("GET", "/api/v1/accounts/" + account, "banker", null);

        assertThat(credit.statusCode()).as(credit.body()).isEqualTo(201);
        JsonNode entry = MAPPER.readTree(credit.body());
        assertThat(entry.get("reference").asText()).isEqualTo("AC-T1");
        assertThat(entry.get("lines").get(0).get("amount").decimalValue().toPlainString()).isEqualTo("1000.00");
        assertThat(debit.statusCode()).as(debit.body()).isEqualTo(201);
        assertThat(MAPPER.readTree(read.body()).get("balance").decimalValue().toPlainString()).isEqualTo("749.50");
        // InsufficientFundsException is unmapped, like every other monolith domain error in this oracle
        assertThat(overdraw.statusCode()).isEqualTo(500);
        assertThat(exact.statusCode()).as(exact.body()).isEqualTo(201);
        assertThat(MAPPER.readTree(emptied.body()).get("balance").decimalValue().toPlainString()).isEqualTo("0.00");
    }

    @Test
    void frozenAccountTakesNoPostingsUntilUnfrozen() throws Exception {
        String account = open("CUST-12345678", "CURRENT");
        String clearing = open("", "INTERNAL");

        HttpResponse<String> freeze = call("POST", "/api/v1/accounts/" + account + "/freeze", "banker",
                "{\"reason\":\"compliance review\"}");
        HttpResponse<String> whileFrozen = post("svc_payment", "AC-F1", account, "CREDIT", clearing, "DEBIT", "10.00");
        HttpResponse<String> unfreeze = call("POST", "/api/v1/accounts/" + account + "/unfreeze", "banker", null);
        HttpResponse<String> again = call("POST", "/api/v1/accounts/" + account + "/unfreeze", "banker", null);
        HttpResponse<String> afterwards = post("svc_payment", "AC-F2", account, "CREDIT", clearing, "DEBIT", "10.00");

        assertThat(freeze.statusCode()).as(freeze.body()).isEqualTo(200);
        assertThat(MAPPER.readTree(freeze.body()).get("status").asText()).isEqualTo("FROZEN");
        assertThat(MAPPER.readTree(freeze.body()).get("freezeReason").asText()).isEqualTo("compliance review");
        assertThat(whileFrozen.statusCode()).isEqualTo(500); // AccountFrozenException
        assertThat(unfreeze.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(unfreeze.body()).get("status").asText()).isEqualTo("ACTIVE");
        assertThat(again.statusCode()).isEqualTo(500); // IllegalStateException: only frozen accounts can be unfrozen
        assertThat(afterwards.statusCode()).isEqualTo(201);
    }

    @Test
    void closeIsNotATransitionTheMonolithHas() throws Exception {
        String account = open("CUST-12345678", "CURRENT");

        HttpResponse<String> close = call("POST", "/api/v1/accounts/" + account + "/close", "banker", null);
        HttpResponse<String> read = call("GET", "/api/v1/accounts/" + account, "banker", null);

        // AccountStatus.CLOSED exists but no Account method sets it; the oracle does not invent one
        assertThat(close.statusCode()).isEqualTo(501);
        assertThat(MAPPER.readTree(close.body()).get("code").asText()).isEqualTo("NOT_IN_MONOLITH");
        assertThat(MAPPER.readTree(read.body()).get("status").asText()).isEqualTo("ACTIVE");
    }

    /**
     * The counterparty registered through {@code accountType: INTERNAL} is read back as the same view its opening
     * answered (so the parity run's read-back after account.open agrees with the command on this side too); it is
     * nobody's account, so a customer gets the same 403 as for another customer's account.
     */
    @Test
    void readsTheRegisteredCounterpartyBackAsItsOpeningAnswered() throws Exception {
        HttpResponse<String> opened = call("POST", "/api/v1/accounts", "banker", "{\"accountType\":\"INTERNAL\",\"currency\":\"AED\"}");
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(201);
        String clearing = MAPPER.readTree(opened.body()).get("accountId").asText();

        HttpResponse<String> read = call("GET", "/api/v1/accounts/" + clearing, "banker", null);
        HttpResponse<String> asService = call("GET", "/api/v1/accounts/" + clearing, "svc_payment", null);
        HttpResponse<String> asCustomer = call("GET", "/api/v1/accounts/" + clearing, "customer", null);

        assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
        assertThat(MAPPER.readTree(read.body())).isEqualTo(MAPPER.readTree(opened.body()));
        assertThat(MAPPER.readTree(read.body()).get("accountType").asText()).isEqualTo("INTERNAL");
        assertThat(MAPPER.readTree(read.body()).get("currency").asText()).isEqualTo("AED");
        assertThat(MAPPER.readTree(read.body()).get("status").asText()).isEqualTo("ACTIVE");
        assertThat(MAPPER.readTree(read.body()).has("balance")).as("the monolith holds no balance for it").isFalse();
        assertThat(asService.statusCode()).isEqualTo(200);
        assertThat(asCustomer.statusCode()).isEqualTo(403);
    }

    @Test
    void enforcesOwnershipAndRoles() throws Exception {
        String account = open("CUST-12345678", "CURRENT");
        String clearing = open("", "INTERNAL");

        assertThat(call("GET", "/api/v1/accounts/" + account, "customer", null).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/accounts/" + account, "other_customer", null).statusCode()).isEqualTo(403);
        assertThat(call("GET", "/api/v1/accounts/" + account, "svc_payment", null).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/accounts/ACC-00000000", "banker", null).statusCode()).isEqualTo(500);
        assertThat(call("GET", "/api/v1/accounts/" + account, "anonymous", null).statusCode()).isEqualTo(401);
        assertThat(call("POST", "/api/v1/accounts", "customer",
                "{\"customerId\":\"CUST-12345678\",\"accountType\":\"CURRENT\",\"currency\":\"AED\"}").statusCode()).isEqualTo(403);
        assertThat(post("banker", "AC-R1", account, "CREDIT", clearing, "DEBIT", "1.00").statusCode()).isEqualTo(403);
        assertThat(post("admin", "AC-R2", account, "CREDIT", clearing, "DEBIT", "1.00").statusCode()).isEqualTo(201);
    }

    /**
     * The oracle compiles the monolith's AmanahFi sources it needs and nothing else (build.gradle lists them one by
     * one): the Account aggregate with the types it references and the Money value object. A file that later
     * appears beside them in amanahfi-platform must not become part of the oracle unnoticed.
     */
    @Test
    void compilesExactlyTheAmanahFiSourcesTheAdapterNeeds() throws Exception {
        // anchored on the adapter (same output directory): naming Account.class here would make javac read its JPA annotations
        Path classes = Path.of(com.bank.parity.oracle.accounts.AmanahFiAccountStore.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertThat(classes).as("the oracle's own class directory, not a jar").isDirectory();
        Set<String> amanahfi;
        try (Stream<Path> walk = Files.walk(classes.resolve("com/amanahfi"))) {
            amanahfi = walk.filter(Files::isRegularFile).map(classes::relativize).map(Path::toString).map(f -> f.replace('\\', '/'))
                    .collect(Collectors.toSet());
        }
        Set<String> expected = Stream.concat(
                Stream.of("Account", "AccountCreatedEvent", "AccountFrozenEvent", "AccountFrozenException",
                                "AccountMarkedIslamicCompliantEvent", "AccountStatus", "AccountType", "AccountUnfrozenEvent",
                                "CbdcWalletCreatedEvent", "InsufficientFundsException", "MoneyDepositedEvent", "MoneyTransferredEvent",
                                "MoneyWithdrawnEvent", "StablecoinWalletCreatedEvent", "Transaction", "TransactionType")
                        .map(c -> "com/amanahfi/accounts/domain/account/" + c + ".class"),
                Stream.of("com/amanahfi/shared/domain/money/Money.class")).collect(Collectors.toSet());
        assertThat(amanahfi).containsExactlyInAnyOrderElementsOf(expected);
    }
}
