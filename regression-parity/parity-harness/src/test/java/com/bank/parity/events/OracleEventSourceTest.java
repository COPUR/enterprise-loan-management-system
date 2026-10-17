package com.bank.parity.events;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Section 2.1 wire format: watermark, window since a watermark, 404 when the recorder is off. */
class OracleEventSourceTest {

    private HttpServer server;
    private final List<String> requests = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();

    private String serve(int status, String watermarkBody, String eventsBody) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/__oracle/events", ex -> {
            requests.add(ex.getRequestURI().toString());
            authorizations.add(ex.getRequestHeaders().getFirst("Authorization"));
            String body = ex.getRequestURI().getPath().endsWith("/watermark") ? watermarkBody : eventsBody;
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void readsTheWatermarkAndTheWindowAfterItWithExactDecimals() throws Exception {
        String base = serve(200, "{\"recorder\":\"on\",\"watermark\":17}",
                "{\"recorder\":\"on\",\"watermark\":19,\"events\":[{\"seq\":18,\"basis\":\"registered\",\"type\":\"LoanDisbursedEvent\","
                        + "\"aggregateType\":\"Loan\",\"aggregateId\":\"LOAN-1\",\"payload\":{\"principalAmount\":{\"amount\":10000.00,\"currency\":\"USD\"}}},"
                        + "{\"seq\":19,\"basis\":\"published\",\"type\":\"CustomerCreditReservedEvent\",\"aggregateType\":\"Customer\","
                        + "\"aggregateId\":\"CUST-1\",\"payload\":{}}]}");
        OracleEventSource source = new OracleEventSource(base + "/");

        assertThat(source.unavailable()).isEmpty();
        Watermark mark = source.watermark();
        List<RecordedEvent> window = source.since(mark);

        assertThat(mark.position(OracleEventSource.STORE)).isEqualTo(17L);
        assertThat(requests).contains("/__oracle/events/watermark", "/__oracle/events?since=17");
        assertThat(window).hasSize(2);
        assertThat(window.getFirst().seq()).isEqualTo(18L);
        assertThat(window.getFirst().basis()).isEqualTo("registered");
        assertThat(window.getFirst().type()).isEqualTo("LoanDisbursedEvent");
        assertThat(window.getFirst().aggregateType()).isEqualTo("Loan");
        assertThat(window.getFirst().aggregateId()).isEqualTo("LOAN-1");
        assertThat(window.getFirst().payload().get("principalAmount").get("amount").toString()).isEqualTo("10000.00");
        assertThat(window.get(1).basis()).isEqualTo("published");
        assertThat(source.describe()).startsWith("oracle recorder at ").doesNotContain("password");
    }

    @Test
    void aRecorderThatIsOffIsUnavailableWithThatReasonAndTheProbeIsAskedOnce() throws Exception {
        String base = serve(404, "", "");
        OracleEventSource source = new OracleEventSource(base);

        assertThat(source.unavailable()).contains("oracle recorder off (" + base + "/__oracle/events/watermark answered 404)");
        assertThat(source.unavailable()).isPresent();
        assertThat(requests).hasSize(1);
    }

    @Test
    void anUnreachableOracleIsATransportErrorNotAnEmptyWindow() {
        OracleEventSource source = new OracleEventSource("http://127.0.0.1:1");

        assertThat(source.unavailable()).get().asString().startsWith("oracle recorder unreachable");
        assertThatThrownBy(source::watermark).isInstanceOf(IllegalStateException.class).hasMessageContaining("127.0.0.1:1");
    }

    /** The recorder sits behind the oracle's security: anonymous is 401, so the run's monolith token is sent. */
    @Test
    void sendsTheRunsMonolithTokenAndReportsA401AsTheTokenBeingRefused() throws Exception {
        String base = serve(200, "{\"recorder\":\"on\",\"watermark\":0}", "{\"recorder\":\"on\",\"watermark\":0,\"events\":[]}");
        OracleEventSource withToken = new OracleEventSource(base, () -> java.util.Optional.of("tok-for-test"));

        assertThat(withToken.unavailable()).isEmpty();
        withToken.since(withToken.watermark());
        assertThat(authorizations).isNotEmpty().allMatch("Bearer tok-for-test"::equals);

        stop();
        String refused = serve(401, "", "");
        assertThat(new OracleEventSource(refused, () -> java.util.Optional.of("tok-for-test")).unavailable())
                .contains("oracle recorder refused the run's monolith token (401 at " + refused + "/__oracle/events/watermark)");
        assertThat(new OracleEventSource(refused).unavailable())
                .contains("oracle recorder answered 401 without a monolith token (use --local-issuer or --token-endpoint)");
    }
}
