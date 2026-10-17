package com.bank.parity.state;

import com.bank.parity.target.Route;
import com.bank.parity.target.RouteTable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * AC-01: the ledger's journal entry has a GET the monolith cannot answer (it has no journal), so its read-back
     * names the side it is played on, and {@code replay} (a fact about the call, not the entry) is dropped from the
     * read-back comparison only. Both default to "both sides, nothing ignored".
     */
    @Test
    void anEntryMayNameTheSidesItIsReadOnAndThePathsItsReadBackIgnores(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path yaml = dir.resolve("state.yaml");
        java.nio.file.Files.writeString(yaml, """
                readBack:
                  thing.create: {read: thing.get, actor: banker}
                  journal.post: {read: journal.get, actor: banker, key: {journalEntryId: $.journalEntryId}, sides: [services], ignore: ["$.replay"]}
                """);

        ReadBackTable table = ReadBackTable.load(yaml);

        ReadBackTable.ReadBack plain = table.forOperation("thing.create").orElseThrow();
        ReadBackTable.ReadBack oneSided = table.forOperation("journal.post").orElseThrow();
        assertThat(plain.sides()).containsExactlyInAnyOrder("monolith", "services");
        assertThat(plain.ignore()).isEmpty();
        assertThat(plain.bothSides()).isTrue();
        assertThat(oneSided.sides()).containsExactly("services");
        assertThat(oneSided.reads("services")).isTrue();
        assertThat(oneSided.reads("monolith")).isFalse();
        assertThat(oneSided.bothSides()).isFalse();
        assertThat(oneSided.ignore()).containsExactly("$.replay");
        assertThat(oneSided.key()).containsEntry("journalEntryId", "$.journalEntryId");
    }

    @Test
    void aSideOtherThanMonolithOrServicesAnEmptySidesListAndANonPathIgnoreAreRefused(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        for (String bad : List.of("sides: [oracle]", "sides: []", "sides: services", "sides: [monolith]", "ignore: [replay]",
                "ignore: \"$.replay\"", "ignore: {oracle: [\"$.x\"]}", "ignore: {monolith: \"$.x\"}", "ignore: {services: [x]}")) {
            java.nio.file.Path yaml = dir.resolve("state.yaml");
            java.nio.file.Files.writeString(yaml, "readBack:\n  journal.post: {read: journal.get, actor: banker, " + bad + "}\n");
            assertThatThrownBy(() -> ReadBackTable.load(yaml)).as(bad)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("journal.post");
        }
    }

    /** A read routed on one side only is fine when the entry reads only that side; otherwise it is refused as before. */
    @Test
    void bindingToTheRoutesChecksTheReadOnlyOnTheSidesTheEntryNames() {
        RouteTable servicesWithJournal = RouteTable.of("services", Map.of(
                "journal.post", Route.simple("svc", "POST", "/journal-entries"),
                "journal.get", Route.simple("svc", "GET", "/journal-entries/${journalEntryId}")));
        RouteTable monolithWithoutJournalGet = RouteTable.of("monolith", Map.of(
                "journal.post", Route.simple("monolith", "POST", "/journal-entries")));
        ReadBackTable.ReadBack servicesOnly = new ReadBackTable.ReadBack("journal.get", "banker", Map.of(), Set.of("services"), List.of());
        ReadBackTable.ReadBack both = new ReadBackTable.ReadBack("journal.get", "banker", Map.of());

        ReadBackTable bound = ReadBackTable.of(Map.of("journal.post", servicesOnly)).withRoutes(monolithWithoutJournalGet, servicesWithJournal);

        assertThat(bound.writes("journal.post")).isTrue();
        assertThat(bound.writes("journal.get")).isFalse();
        assertThatThrownBy(() -> ReadBackTable.of(Map.of("journal.post", both)).withRoutes(monolithWithoutJournalGet, servicesWithJournal))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("journal.get").hasMessageContaining("monolith");
    }

    /**
     * Open finance writes are played by TPP actors whose identity differs by step, so a read-back may say
     * {@code actor: ${step.actor}}: it is played as whoever wrote. A fixed actor stays fixed.
     */
    @Test
    void aReadBackMayBePlayedAsTheWritingActor() {
        ReadBackTable table = ReadBackTable.load(java.nio.file.Path.of("src/test/resources/state-fixture/step-actor.yaml"));

        ReadBackTable.ReadBack create = table.forOperation("thing.create").orElseThrow();
        ReadBackTable.ReadBack close = table.forOperation("thing.close").orElseThrow();
        assertThat(create.actor()).isEqualTo(ReadBackTable.STEP_ACTOR);
        assertThat(create.fixedActor()).isEmpty();
        assertThat(create.actorFor("of_tpp_other")).isEqualTo("of_tpp_other");
        assertThat(create.key()).containsEntry("id", "$.id");
        assertThat(close.fixedActor()).contains("banker");
        assertThat(close.actorFor("of_tpp_other")).isEqualTo("banker");
    }

    /**
     * A command's answer may carry what its store does not: response metadata ({@code Meta.IdempotencyReplay}) or
     * the amount as sent where the store keeps it at the currency scale. The entry names those paths and the
     * read-back compares the rest. An entry without {@code ignore} ignores nothing; a path must be a JSON path.
     */
    @Test
    void aReadBackMayLeaveOutPathsItsAnswerCarriesButItsStoreDoesNot() {
        ReadBackTable table = ReadBackTable.load(java.nio.file.Path.of("src/test/resources/state-fixture/ignore.yaml"));

        assertThat(table.forOperation("thing.create").orElseThrow().ignore()).containsExactly("$.Meta.Replay", "$.echo.amount");
        assertThat(table.forOperation("thing.close").orElseThrow().ignore()).isEmpty();
        assertThat(new ReadBackTable.ReadBack("thing.get", "banker", Map.of()).ignore()).isEmpty();
        assertThatThrownBy(() -> ReadBackTable.load(java.nio.file.Path.of("src/test/resources/state-invalid/ignore-not-a-path.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("readBack.thing.create.ignore");
    }

    /**
     * Review round 12, M4 and m1: a path a side's answer carries but its store does not may be left out on that
     * side only ({@code ignore: {both: [...], monolith: [...], services: [...]}}; a plain list is both), and the
     * services side, the one under test, can never be left out of a read-back.
     */
    @Test
    void anIgnoreMayNameTheSideItAppliesToAndTheServicesSideIsAlwaysRead(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path yaml = dir.resolve("state.yaml");
        java.nio.file.Files.writeString(yaml, """
                readBack:
                  vrp.payment.create: {read: vrp.payment.get, actor: banker, ignore: {both: ["$.Meta.IdempotencyReplay"], monolith: ["$.Data.InstructedAmount.Amount"]}}
                  thing.create: {read: thing.get, actor: banker, ignore: ["$.echo"]}
                """);

        ReadBackTable table = ReadBackTable.load(yaml);

        ReadBackTable.ReadBack collection = table.forOperation("vrp.payment.create").orElseThrow();
        assertThat(collection.ignore()).containsExactly("$.Meta.IdempotencyReplay");
        assertThat(collection.ignoreOn("monolith")).containsExactly("$.Meta.IdempotencyReplay", "$.Data.InstructedAmount.Amount");
        assertThat(collection.ignoreOn("services")).containsExactly("$.Meta.IdempotencyReplay");
        ReadBackTable.ReadBack plain = table.forOperation("thing.create").orElseThrow();
        assertThat(plain.ignoreOn("monolith")).containsExactly("$.echo");
        assertThat(plain.ignoreOn("services")).containsExactly("$.echo");
        assertThatThrownBy(() -> new ReadBackTable.ReadBack("thing.get", "banker", Map.of(), Set.of("monolith"), List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("services");
        assertThatThrownBy(() -> new ReadBackTable.ReadBack("thing.get", "banker", Map.of(), null, List.of(), Map.of("oracle", List.of("$.x"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("oracle");
    }

    @Test
    void aRouteEffectOtherThanReadOrWriteIsRefused() {
        assertThatThrownBy(() -> new Route("svc", "POST", "/x", Map.of(), null, null, null, "maybe"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("effect");
    }
}
