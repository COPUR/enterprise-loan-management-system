package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.hibernate.cfg.MappingSettings;
import org.hibernate.type.format.FormatMapper;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Hibernate's JSON FormatMapper for the provider's persistence unit, including the outbox payload.
 *
 * <p>Spring Data merges an entity with an assigned id, and a merge deep-copies each JSON attribute
 * through the FormatMapper. Hibernate's default Jackson mapper reads every JSON decimal back as a
 * double, so an outbox amount of 123456789012345.6789 was written as 123456789012345.67 while
 * payment_transaction kept the exact NUMERIC(19,4) value. This mapper reads decimals as BigDecimal,
 * keeping their scale, and writes them without exponent notation, so no binary floating point sits
 * between the aggregate and the outbox (UAE-C05, XD-01).
 */
@Configuration(proxyBeanMethods = false)
public class ExactJsonFormatMapperConfiguration {

    @Bean
    HibernatePropertiesCustomizer exactJsonFormatMapperCustomizer() {
        FormatMapper formatMapper = exactJsonFormatMapper();
        return properties -> properties.put(MappingSettings.JSON_FORMAT_MAPPER, formatMapper);
    }

    /** Registers the same service-loaded modules as Hibernate's default mapper. */
    public static FormatMapper exactJsonFormatMapper() {
        ObjectMapper mapper = JsonMapper.builder()
                .findAndAddModules()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
                .build();
        return new JacksonJsonFormatMapper(mapper);
    }
}
