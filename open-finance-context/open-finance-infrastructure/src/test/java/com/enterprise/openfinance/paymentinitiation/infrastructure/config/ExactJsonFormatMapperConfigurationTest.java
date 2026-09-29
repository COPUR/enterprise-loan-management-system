package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.hibernate.cfg.MappingSettings;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class ExactJsonFormatMapperConfigurationTest {

    private static final Type PAYLOAD = Map.class;

    /**
     * The deep copy Hibernate performs on merge: toString, then fromString. The amount must come back
     * as the same BigDecimal, scale included (UAE-C05).
     */
    @ParameterizedTest
    @ValueSource(strings = {"999999999999999.9999", "123456789012345.6789", "100.10", "0.0001", "100"})
    void shouldDeepCopyAnOutboxAmountWithoutABinaryFloatingPointRoundTrip(String amount) {
        JacksonJsonFormatMapper mapper = (JacksonJsonFormatMapper) ExactJsonFormatMapperConfiguration.exactJsonFormatMapper();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("amount", new BigDecimal(amount));
        payload.put("currency", "AED");
        payload.put("requestedExecutionDate", null);

        String json = mapper.toString(payload, PAYLOAD);
        Map<String, Object> copy = mapper.fromString(json, PAYLOAD);

        assertThat(json)
                .contains("\"amount\":" + amount + ",")
                .doesNotContainPattern("\"amount\":[^,}]*[eE]");
        assertThat(copy.get("amount")).isInstanceOf(Number.class);
        assertThat(new BigDecimal(copy.get("amount").toString())).isEqualByComparingTo(amount);
        assertThat(copy.get("amount").toString()).isEqualTo(amount);
        assertThat(copy).containsEntry("currency", "AED").containsEntry("requestedExecutionDate", null);
    }

    /**
     * The mapper the customizer registers must itself be exact: Hibernate's default
     * JacksonJsonFormatMapper is the same type, so a type check alone would pass with the mapper that
     * turns 123456789012345.6789 into 123456789012345.67 on merge (DB-01, UAE-C05).
     */
    @Test
    void shouldRegisterTheExactMapperAsHibernatesJsonFormatMapper() {
        Map<String, Object> properties = new HashMap<>();

        new ExactJsonFormatMapperConfiguration().exactJsonFormatMapperCustomizer().customize(properties);

        assertThat(properties.get(MappingSettings.JSON_FORMAT_MAPPER)).isInstanceOf(JacksonJsonFormatMapper.class);
        JacksonJsonFormatMapper registered = (JacksonJsonFormatMapper) properties.get(MappingSettings.JSON_FORMAT_MAPPER);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("amount", new BigDecimal("123456789012345.6789"));

        Map<String, Object> copy = registered.fromString(registered.toString(payload, PAYLOAD), PAYLOAD);

        assertThat(copy.get("amount")).hasToString("123456789012345.6789");
    }
}
