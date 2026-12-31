package com.bank.compliance.infrastructure.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Enforces strict typed JSON contract serialization for compliance REST endpoints.
 */
@Configuration
public class ComplianceTypedContractConfiguration {

    public static ObjectMapper strictContractObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
        mapper.configure(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, true);
        mapper.configure(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, true);
        mapper.configure(JsonParser.Feature.STRICT_DUPLICATE_DETECTION, true);
        mapper.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        return mapper;
    }

    public static HttpMessageConverter<Object> strictJsonHttpMessageConverter() {
        return new StrictJsonHttpMessageConverter(strictContractObjectMapper());
    }

    @Bean
    public HttpMessageConverter<Object> complianceStrictJsonConverter() {
        return strictJsonHttpMessageConverter();
    }

    private static final class StrictJsonHttpMessageConverter extends AbstractHttpMessageConverter<Object> {
        private final ObjectMapper objectMapper;

        private StrictJsonHttpMessageConverter(ObjectMapper objectMapper) {
            super(StandardCharsets.UTF_8, MediaType.APPLICATION_JSON, new MediaType("application", "*+json"));
            this.objectMapper = objectMapper;
        }

        @Override
        protected boolean supports(Class<?> clazz) {
            return !byte[].class.equals(clazz) && !String.class.equals(clazz);
        }

        @Override
        protected Object readInternal(Class<?> clazz, HttpInputMessage inputMessage) throws IOException {
            try {
                return objectMapper.readValue(inputMessage.getBody(), clazz);
            } catch (IOException ex) {
                throw new HttpMessageNotReadableException("Typed JSON contract violation: " + ex.getMessage(), ex, inputMessage);
            }
        }

        @Override
        protected void writeInternal(Object value, HttpOutputMessage outputMessage) throws IOException {
            try {
                objectMapper.writeValue(outputMessage.getBody(), value);
            } catch (IOException ex) {
                throw new HttpMessageNotWritableException("Failed to serialize typed JSON contract: " + ex.getMessage(), ex);
            }
        }
    }
}
