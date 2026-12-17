package com.bank.infrastructure.event;

import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.ValueObject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Table;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * JPA-based Event Store implementation.
 *
 * Persists domain events with real aggregate/record identifiers (never placeholder event IDs)
 * and supports bounded batch migration of legacy placeholder rows.
 */
@Component
@Transactional
public class JpaEventStore implements EventStore {

    private static final int MAX_MIGRATION_BATCH_SIZE = 500;
    private static final List<String> RECORD_ID_ACCESSORS = List.of(
            "getLoanId",
            "getPaymentId",
            "getMandateId",
            "getWalletId",
            "getAccountId",
            "getOrderId",
            "getSettlementId",
            "getScreeningId",
            "getProductId",
            "getComplianceId",
            "getRecordId",
            "getEntityId",
            "getCustomerId"
    );
    private static final List<String> RECORD_ID_JSON_FIELDS = List.of(
            "aggregateId",
            "loanId",
            "paymentId",
            "mandateId",
            "walletId",
            "accountId",
            "orderId",
            "settlementId",
            "screeningId",
            "productId",
            "complianceId",
            "recordId",
            "entityId",
            "customerId"
    );
    private static final Set<String> EXCLUDED_ID_ACCESSORS = Set.of(
            "getEventId",
            "getCorrelationId",
            "getCausationId",
            "getTraceId"
    );

    @PersistenceContext
    private EntityManager entityManager;

    private final ObjectMapper objectMapper;

    public JpaEventStore(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null ? null : objectMapper.copy();
    }

    @Override
    public void store(DomainEvent event) {
        EventEntity entity = new EventEntity(event, objectMapper);
        entityManager.persist(entity);
    }

    @Override
    public void store(List<DomainEvent> events) {
        events.forEach(this::store);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DomainEvent> getEvents(String aggregateId) {
        List<EventEntity> entities = entityManager
                .createQuery(
                        "SELECT e FROM EventEntity e WHERE e.aggregateId = :aggregateId ORDER BY e.version",
                        EventEntity.class
                )
                .setParameter("aggregateId", aggregateId)
                .getResultList();

        return entities.stream()
                .map(entity -> entity.toDomainEvent(objectMapper))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DomainEvent> getEventsFromVersion(String aggregateId, Long version) {
        List<EventEntity> entities = entityManager
                .createQuery(
                        "SELECT e FROM EventEntity e WHERE e.aggregateId = :aggregateId "
                                + "AND e.version >= :version ORDER BY e.version",
                        EventEntity.class
                )
                .setParameter("aggregateId", aggregateId)
                .setParameter("version", version)
                .getResultList();

        return entities.stream()
                .map(entity -> entity.toDomainEvent(objectMapper))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DomainEvent> getEventsByType(Class<? extends DomainEvent> eventType) {
        List<EventEntity> entities = entityManager
                .createQuery(
                        "SELECT e FROM EventEntity e WHERE e.eventType = :eventType ORDER BY e.occurredOn",
                        EventEntity.class
                )
                .setParameter("eventType", eventType.getSimpleName())
                .getResultList();

        return entities.stream()
                .map(entity -> entity.toDomainEvent(objectMapper))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DomainEvent> getEventsByTimeRange(Instant from, Instant to) {
        List<EventEntity> entities = entityManager
                .createQuery(
                        "SELECT e FROM EventEntity e WHERE e.occurredOn BETWEEN :from AND :to "
                                + "ORDER BY e.occurredOn",
                        EventEntity.class
                )
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();

        return entities.stream()
                .map(entity -> entity.toDomainEvent(objectMapper))
                .toList();
    }

    /**
     * Backfills legacy rows whose {@code aggregateId} equals the placeholder {@code eventId}.
     * Bounded to {@code MAX_MIGRATION_BATCH_SIZE} rows per invocation to avoid table-scan spikes.
     *
     * @param maxBatchSize requested maximum rows to migrate in one batch
     * @return count of migrated rows
     */
    public int migrateLegacyAggregateIds(int maxBatchSize) {
        if (maxBatchSize <= 0) {
            throw new IllegalArgumentException("maxBatchSize must be positive");
        }
        int boundedLimit = Math.min(maxBatchSize, MAX_MIGRATION_BATCH_SIZE);
        List<EventEntity> legacyRows = entityManager
                .createQuery(
                        "SELECT e FROM EventEntity e WHERE e.aggregateId = e.eventId ORDER BY e.id ASC",
                        EventEntity.class
                )
                .setMaxResults(boundedLimit)
                .getResultList();

        int migrated = 0;
        for (EventEntity row : legacyRows) {
            String resolved = resolveLegacyRecordId(row, objectMapper);
            if (resolved != null && !resolved.equals(row.getEventId())) {
                row.updateAggregateId(resolved);
                entityManager.merge(row);
                migrated++;
            }
        }
        return migrated;
    }

    static String resolveAggregateId(DomainEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("DomainEvent must not be null");
        }
        String explicit = normalizeNonBlank(event.getAggregateId());
        if (explicit != null) {
            return explicit;
        }
        String owningPrefix = extractOwningPrefix(event.getClass().getSimpleName());
        if (owningPrefix != null) {
            String capitalized = Character.toUpperCase(owningPrefix.charAt(0)) + owningPrefix.substring(1);
            String owned = invokeRecordIdAccessor(event, "get" + capitalized + "Id");
            if (owned != null) {
                return owned;
            }
        }
        for (String accessorName : RECORD_ID_ACCESSORS) {
            String extracted = invokeRecordIdAccessor(event, accessorName);
            if (extracted != null) {
                return extracted;
            }
        }
        for (Method method : event.getClass().getMethods()) {
            if (method.getParameterCount() == 0
                    && !EXCLUDED_ID_ACCESSORS.contains(method.getName())
                    && method.getName().startsWith("get")
                    && method.getName().endsWith("Id")) {
                String extracted = coerceRecordId(invokeZeroArg(event, method));
                if (extracted != null) {
                    return extracted;
                }
            }
        }
        throw new IllegalArgumentException(
                "DomainEvent " + event.getClass().getSimpleName()
                        + " must expose a non-blank aggregate/record identifier"
        );
    }

    private static String resolveLegacyRecordId(EventEntity row, ObjectMapper mapper) {
        if (mapper != null && row.getEventData() != null && !row.getEventData().isBlank()) {
            try {
                JsonNode tree = mapper.readTree(row.getEventData());
                String owningPrefix = extractOwningPrefix(row.getEventType());
                if (owningPrefix != null) {
                    String owned = extractJsonFieldId(tree, owningPrefix + "Id", row.getEventId());
                    if (owned != null) {
                        return owned;
                    }
                }
                for (String field : RECORD_ID_JSON_FIELDS) {
                    String text = extractJsonFieldId(tree, field, row.getEventId());
                    if (text != null) {
                        return text;
                    }
                }
            } catch (Exception ignored) {
                // Fall back to domain event deserialization below when payload is custom encoded.
            }
        }
        try {
            return resolveAggregateId(row.toDomainEvent(mapper));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String extractJsonFieldId(JsonNode tree, String field, String eventId) {
        JsonNode candidate = tree.get(field);
        if (candidate == null || candidate.isNull()) {
            return null;
        }
        String text = candidate.isTextual()
                ? normalizeNonBlank(candidate.asText())
                : normalizeNonBlank(candidate.path("value").asText(null));
        if (text != null && !text.equals(eventId)) {
            return text;
        }
        return null;
    }

    private static String extractOwningPrefix(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return null;
        }
        String trimmed = eventType.trim();
        int end = 1;
        while (end < trimmed.length() && Character.isLowerCase(trimmed.charAt(end))) {
            end++;
        }
        return trimmed.substring(0, end).toLowerCase(Locale.ROOT);
    }

    private static String invokeRecordIdAccessor(DomainEvent event, String methodName) {
        try {
            Method method = event.getClass().getMethod(methodName);
            return coerceRecordId(invokeZeroArg(event, method));
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Object invokeZeroArg(DomainEvent event, Method method) {
        try {
            return method.invoke(event);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static String coerceRecordId(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof ValueObject vo) {
            if (vo.isEmpty()) {
                return null;
            }
            String viaGetter = invokeValueGetter(vo);
            return viaGetter != null ? viaGetter : normalizeNonBlank(vo.toString());
        }
        if (value instanceof UUID uuid) {
            return uuid.toString();
        }
        return normalizeNonBlank(value.toString());
    }

    private static String invokeValueGetter(ValueObject valueObject) {
        try {
            Method m = valueObject.getClass().getMethod("getValue");
            Object inner = m.invoke(valueObject);
            return inner == null ? null : normalizeNonBlank(inner.toString());
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static String normalizeNonBlank(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    /**
     * JPA Entity for storing domain events.
     */
    @Entity
    @Table(name = "domain_events")
    public static class EventEntity {

        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(name = "event_id", nullable = false, unique = true)
        private String eventId;

        @Column(name = "aggregate_id", nullable = false)
        private String aggregateId;

        @Column(name = "event_type", nullable = false)
        private String eventType;

        @Column(name = "event_data", nullable = false, columnDefinition = "TEXT")
        private String eventData;

        @Column(name = "occurred_on", nullable = false)
        private Instant occurredOn;

        @Column(name = "version", nullable = false)
        private Long version;

        protected EventEntity() {
        }

        public EventEntity(DomainEvent event, ObjectMapper objectMapper) {
            if (event == null) {
                throw new IllegalArgumentException("DomainEvent must not be null");
            }
            if (objectMapper == null) {
                throw new IllegalArgumentException("ObjectMapper must not be null");
            }
            this.eventId = normalizeNonBlank(event.getEventId());
            if (this.eventId == null) {
                throw new IllegalArgumentException("DomainEvent eventId must be non-blank");
            }
            this.aggregateId = resolveAggregateId(event);
            this.eventType = event.getClass().getSimpleName();
            this.occurredOn = event.getOccurredOn();
            this.version = 1L;

            try {
                this.eventData = objectMapper.writeValueAsString(event);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize event", e);
            }
        }

        public DomainEvent toDomainEvent(ObjectMapper objectMapper) {
            try {
                Class<?> eventClass = Class.forName(
                        "com.bank." + eventType.toLowerCase(Locale.ROOT) + ".domain." + eventType
                );
                return (DomainEvent) objectMapper.readValue(eventData, eventClass);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to deserialize event", e);
            }
        }

        void updateAggregateId(String realAggregateId) {
            String normalized = normalizeNonBlank(realAggregateId);
            if (normalized == null || normalized.equals(this.eventId)) {
                throw new IllegalArgumentException("Resolved aggregateId must be non-blank and distinct from eventId");
            }
            this.aggregateId = normalized;
        }

        public Long getId() {
            return id;
        }

        public String getEventId() {
            return eventId;
        }

        public String getAggregateId() {
            return aggregateId;
        }

        public String getEventType() {
            return eventType;
        }

        public String getEventData() {
            return eventData;
        }

        public Instant getOccurredOn() {
            return occurredOn;
        }

        public Long getVersion() {
            return version;
        }
    }
}
