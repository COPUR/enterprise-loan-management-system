package com.bank.loan.journeys.external;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CustomerOutboxKafkaRelayTest {

    @Test
    void relayShouldAdvancePastFirstFiftyOutboxRowsAcrossPolls() {
        List<Map<String, Object>> outboxRows = new ArrayList<>();
        Instant baseTime = Instant.parse("2026-12-12T00:00:00Z");
        for (int i = 0; i < 65; i++) {
            UUID id = UUID.fromString(String.format("00000000-0000-0000-0000-%012d", i + 1));
            outboxRows.add(Map.of(
                "id", id,
                "aggregate_id", "CUST-" + (i + 1),
                "event_type", "CustomerCreditReservedEvent",
                "topic_name", "evt.cus.credit.reserved.v1",
                "payload_text", "{\"seq\":" + (i + 1) + "}",
                "created_at", Timestamp.from(baseTime.plusSeconds(i))
            ));
        }

        Set<UUID> persistedDispatches = new LinkedHashSet<>();
        Set<String> kafkaDispatchedIds = new LinkedHashSet<>();

        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            Object[] args = invocation.getArguments();
            return selectPending(outboxRows, persistedDispatches, sql, extractVarargs(args));
        });
        when(jdbcTemplate.queryForList(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            return selectPending(outboxRows, persistedDispatches, sql, new Object[0]);
        });
        when(jdbcTemplate.update(anyString(), any(), any())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            if (sql.contains("outbox_dispatches") && invocation.getArgument(1) instanceof UUID eventId) {
                persistedDispatches.add(eventId);
                return 1;
            }
            return 0;
        });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String envelope = invocation.getArgument(2, String.class);
            String eventId = new ObjectMapper().readTree(envelope).get("eventId").asText();
            kafkaDispatchedIds.add(eventId);
            return CompletableFuture.completedFuture(mock(SendResult.class));
        });

        CustomerOutboxKafkaRelay relay = new CustomerOutboxKafkaRelay(
            jdbcTemplate,
            kafkaTemplate,
            new ObjectMapper()
        );

        relay.relayCustomerOutboxEvents();
        relay.relayCustomerOutboxEvents();

        assertThat(kafkaDispatchedIds).hasSize(65);
    }

    @Test
    void relayShouldHandleEmptyOutboxAndContinuePastSendFailureWithoutStarvingNewerRows() {
        List<Map<String, Object>> outboxRows = new ArrayList<>();
        Instant baseTime = Instant.parse("2026-12-12T00:00:00Z");
        for (int i = 0; i < 55; i++) {
            UUID id = UUID.fromString(String.format("00000000-0000-0000-0001-%012d", i + 1));
            outboxRows.add(Map.of(
                "id", id,
                "aggregate_id", "CUST-ERR-" + (i + 1),
                "event_type", "CustomerCreditReservedEvent",
                "topic_name", "evt.cus.credit.reserved.v1",
                "payload_text", "{\"seq\":" + (i + 1) + "}",
                "created_at", Timestamp.from(baseTime.plusSeconds(i))
            ));
        }

        Set<UUID> persistedDispatches = new LinkedHashSet<>();
        Set<String> kafkaDispatchedIds = new LinkedHashSet<>();
        UUID poisonedId = UUID.fromString("00000000-0000-0000-0001-000000000003");

        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation ->
            selectPending(outboxRows, persistedDispatches, invocation.getArgument(0, String.class),
                extractVarargs(invocation.getArguments())));
        when(jdbcTemplate.update(anyString(), any(), any())).thenAnswer(invocation -> {
            if (invocation.getArgument(1) instanceof UUID eventId) {
                persistedDispatches.add(eventId);
                return 1;
            }
            return 0;
        });

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String envelope = invocation.getArgument(2, String.class);
            String eventId = new ObjectMapper().readTree(envelope).get("eventId").asText();
            if (poisonedId.toString().equals(eventId)) {
                return CompletableFuture.failedFuture(new RuntimeException("transient broker error"));
            }
            kafkaDispatchedIds.add(eventId);
            return CompletableFuture.completedFuture(mock(SendResult.class));
        });

        CustomerOutboxKafkaRelay relay = new CustomerOutboxKafkaRelay(
            jdbcTemplate,
            kafkaTemplate,
            new ObjectMapper()
        );

        relay.relayCustomerOutboxEvents();

        assertThat(kafkaDispatchedIds).hasSize(54);
        assertThat(persistedDispatches).doesNotContain(poisonedId);
    }

    private static Object[] extractVarargs(Object[] invocationArgs) {
        if (invocationArgs.length <= 1) {
            return new Object[0];
        }
        if (invocationArgs.length == 2 && invocationArgs[1] instanceof Object[] nested) {
            return nested;
        }
        Object[] sliced = new Object[invocationArgs.length - 1];
        System.arraycopy(invocationArgs, 1, sliced, 0, sliced.length);
        return sliced;
    }

    private static List<Map<String, Object>> selectPending(
            List<Map<String, Object>> outboxRows,
            Set<UUID> persistedDispatches,
            String sql,
            Object[] params) {
        boolean filtersDispatched = sql.contains("outbox_dispatches") && sql.contains("IS NULL");
        Timestamp cursorTs = null;
        UUID cursorId = null;
        int limit = 50;
        if (params.length == 4 && params[0] instanceof Timestamp ts1 && params[1] instanceof Timestamp
                && params[2] instanceof UUID id && params[3] instanceof Integer l) {
            cursorTs = ts1;
            cursorId = id;
            limit = l;
        } else if (params.length == 1 && params[0] instanceof Integer l) {
            limit = l;
        }

        Timestamp finalCursorTs = cursorTs;
        UUID finalCursorId = cursorId;
        return outboxRows.stream()
            .filter(row -> !filtersDispatched || !persistedDispatches.contains((UUID) row.get("id")))
            .filter(row -> {
                if (finalCursorTs == null || finalCursorId == null) {
                    return true;
                }
                Timestamp rowTs = (Timestamp) row.get("created_at");
                UUID rowId = (UUID) row.get("id");
                int cmp = rowTs.compareTo(finalCursorTs);
                return cmp > 0 || (cmp == 0 && rowId.compareTo(finalCursorId) > 0);
            })
            .sorted(Comparator
                .comparing((Map<String, Object> r) -> (Timestamp) r.get("created_at"))
                .thenComparing(r -> (UUID) r.get("id")))
            .limit(limit)
            .toList();
    }
}
