package com.bank.parity.state;

import com.bank.parity.target.Route;
import com.bank.parity.target.RouteTable;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Review M1: which operations move state is decided by the HTTP method (POST, PUT, PATCH, DELETE write; GET does
 * not) unless the route marks it otherwise ({@code effect: read} on a POST lookup, {@code effect: write} on a GET
 * that moves state). The runner asks this table, so a write without a read-back is reported, never "not applicable".
 */
class ReadBackTableTest {

    private static final RouteTable MONOLITH = RouteTable.of("monolith", Map.of(
            "thing.create", Route.simple("monolith", "POST", "/things"),
            "thing.get", Route.simple("monolith", "GET", "/things/${id}"),
            "thing.close", Route.simple("monolith", "DELETE", "/things/${id}"),
            "thing.rename", Route.simple("monolith", "PATCH", "/things/${id}"),
            "thing.replace", Route.simple("monolith", "PUT", "/things/${id}"),
            "thing.lookup", new Route("monolith", "POST", "/things/lookup", Map.of(), null, null, null, "read"),
            "thing.touch", new Route("monolith", "GET", "/things/${id}/touch", Map.of(), null, null, null, "write")));
    private static final RouteTable SERVICES = RouteTable.of("services", Map.of(
            "thing.create", Route.simple("svc", "POST", "/things"),
            "thing.get", Route.simple("svc", "GET", "/things/${id}"),
            "thing.close", Route.simple("svc", "DELETE", "/things/${id}"),
            "thing.rename", Route.simple("svc", "PATCH", "/things/${id}"),
            "thing.replace", Route.simple("svc", "PUT", "/things/${id}"),
            "thing.lookup", new Route("svc", "POST", "/things/lookup", Map.of(), null, null, null, "read"),
            "thing.touch", new Route("svc", "GET", "/things/${id}/touch", Map.of(), null, null, null, "write")));

    @Test
    void boundToTheRoutesAWriteIsAnyNonGetMethodUnlessTheRouteSaysOtherwise() {
        ReadBackTable table = ReadBackTable.of(Map.of("thing.create", new ReadBackTable.ReadBack("thing.get", "banker", Map.of())))
                .withRoutes(MONOLITH, SERVICES);

        assertThat(table.writes("thing.create")).isTrue();
        assertThat(table.writes("thing.close")).isTrue();
        assertThat(table.writes("thing.rename")).isTrue();
        assertThat(table.writes("thing.replace")).isTrue();
        assertThat(table.writes("thing.get")).isFalse();
        assertThat(table.writes("thing.lookup")).as("a POST the route marks effect: read").isFalse();
        assertThat(table.writes("thing.touch")).as("a GET the route marks effect: write").isTrue();
        assertThat(table.writes("thing.unknown")).as("an unrouted operation cannot be played at all").isFalse();
        assertThat(table.forOperation("thing.create")).isPresent();
        assertThat(table.forOperation("thing.close")).isEmpty();
    }

    @Test
    void withoutRoutesTheOperationsWithAReadBackAreTheWritesUnlessTold() {
        ReadBackTable implied = ReadBackTable.of(Map.of("thing.create", new ReadBackTable.ReadBack("thing.get", "banker", Map.of())));
        ReadBackTable told = ReadBackTable.of(Map.of("thing.create", new ReadBackTable.ReadBack("thing.get", "banker", Map.of())),
                java.util.Set.of("thing.create", "thing.close"));

        assertThat(implied.writes("thing.create")).isTrue();
        assertThat(implied.writes("thing.close")).isFalse();
        assertThat(told.writes("thing.close")).isTrue();
        assertThat(told.writes("thing.get")).isFalse();
    }

    @Test
    void bindingToTheRoutesStillRefusesAReadNeitherSideRoutes() {
        ReadBackTable table = ReadBackTable.of(Map.of("thing.create", new ReadBackTable.ReadBack("thing.fetch", "banker", Map.of())));

        assertThatThrownBy(() -> table.withRoutes(MONOLITH, SERVICES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("thing.fetch");
    }

    @Test
    void aRouteEffectOtherThanReadOrWriteIsRefused() {
        assertThatThrownBy(() -> new Route("svc", "POST", "/x", Map.of(), null, null, null, "maybe"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("effect");
    }
}
