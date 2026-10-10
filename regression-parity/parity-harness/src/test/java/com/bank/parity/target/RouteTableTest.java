package com.bank.parity.target;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RouteTableTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final RouteTable table = RouteTable.load(Path.of("src/test/resources/catalog-fixture/routes/services.yaml"));

    @Test
    void loadsRoutesByOperation() {
        Route route = table.route("demo.create").orElseThrow();

        assertThat(route.service()).isEqualTo("svc-demo");
        assertThat(route.method()).isEqualTo("POST");
        assertThat(route.path()).isEqualTo("/things");
        assertThat(table.route("demo.unknown")).isEmpty();
        assertThat(table.target()).isEqualTo("services");
    }

    @Test
    void requestTransformSetsRenamesAndRemovesFields() throws Exception {
        Route route = table.route("demo.create").orElseThrow();
        var body = mapper.readTree("{\"name\":\"widget\",\"legacyFlag\":true,\"amount\":10}");

        var out = route.transformRequest(body, Map.of("currency", mapper.readTree("\"USD\"")));

        assertThat(out).isEqualTo(mapper.readTree("{\"displayName\":\"widget\",\"amount\":10,\"currency\":\"USD\"}"));
        assertThat(body.has("legacyFlag")).as("input untouched").isTrue();
    }

    @Test
    void requestSetDoesNotOverrideAnExplicitValue() throws Exception {
        Route route = table.route("demo.create").orElseThrow();
        var body = mapper.readTree("{\"name\":\"w\",\"currency\":\"AED\"}");

        var out = route.transformRequest(body, Map.of("currency", mapper.readTree("\"USD\"")));

        assertThat(out.get("currency").asText()).isEqualTo("AED");
    }

    @Test
    void responseTransformRenamesBackToMonolithNames() throws Exception {
        Route route = table.route("demo.create").orElseThrow();

        var out = route.transformResponse(mapper.readTree("{\"displayName\":\"widget\",\"id\":\"1\"}"));

        assertThat(out).isEqualTo(mapper.readTree("{\"name\":\"widget\",\"id\":\"1\"}"));
    }

    @Test
    void routeWithoutTransformsPassesBodiesThrough() throws Exception {
        Route route = table.route("demo.get").orElseThrow();
        var body = mapper.readTree("{\"a\":1}");

        assertThat(route.transformRequest(body, Map.of())).isEqualTo(body);
        assertThat(route.transformResponse(body)).isEqualTo(body);
    }

    @Test
    void requestReplaceOverwritesANestedFieldThatIsPresent() throws Exception {
        Route route = table.route("demo.upload").orElseThrow();
        var body = mapper.readTree("{\"Data\":{\"ConsentId\":\"CONS-1\",\"FileName\":\"f.csv\"}}");

        var out = route.transformRequest(body, Map.of("seedConsentId", mapper.readTree("\"CONS-SEED\"")));

        assertThat(out).isEqualTo(mapper.readTree("{\"Data\":{\"ConsentId\":\"CONS-SEED\",\"FileName\":\"f.csv\"}}"));
        assertThat(body.get("Data").get("ConsentId").asText()).as("input untouched").isEqualTo("CONS-1");
    }

    @Test
    void requestReplaceNeverAddsAFieldTheStepDidNotSend() throws Exception {
        Route route = table.route("demo.upload").orElseThrow();
        var vars = Map.of("seedConsentId", mapper.readTree("\"CONS-SEED\""));

        assertThat(route.transformRequest(mapper.readTree("{\"Data\":{\"FileName\":\"f.csv\"}}"), vars))
                .isEqualTo(mapper.readTree("{\"Data\":{\"FileName\":\"f.csv\"}}"));
        assertThat(route.transformRequest(mapper.readTree("{\"Other\":1}"), vars))
                .isEqualTo(mapper.readTree("{\"Other\":1}"));
        assertThat(route.transformRequest(mapper.readTree("\"not an object\""), vars))
                .isEqualTo(mapper.readTree("\"not an object\""));
    }
}
