package com.bank.loan.journeys;

import com.bank.customer.application.CustomerNotFoundException;
import com.bank.loan.application.LoanNotFoundException;
import com.bank.payment.application.PaymentNotFoundException;
import com.bank.shared.domain.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@SpringBootApplication
@EnableKafka
@EnableScheduling
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@EntityScan(basePackages = "com.bank.customer.infrastructure.persistence")
@EnableJpaRepositories(
    basePackages = "com.bank.customer.infrastructure.persistence",
    considerNestedRepositories = true
)
@ComponentScan(
    basePackages = {
        "com.bank.loan.journeys",
        "com.bank.customer",
        "com.bank.loan",
        "com.bank.payment"
    },
    excludeFilters = {
        @ComponentScan.Filter(
            type = FilterType.REGEX,
            pattern = ".*\\.enhanced\\..*|.*\\.fraud\\..*"
        ),
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {
                com.bank.loan.infrastructure.repository.OptimizedLoanRepository.class,
                com.bank.loan.infrastructure.external.CustomerCreditServiceAdapter.class
            }
        )
    }
)
public class LendJourneysApplication {

    public static void main(String[] args) {
        SpringApplication.run(LendJourneysApplication.class, args);
    }

    @Bean
    @ConditionalOnMissingBean(ObjectMapper.class)
    ObjectMapper objectMapper() {
        return new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Bean
    @ConditionalOnMissingBean(KafkaTemplate.class)
    KafkaTemplate<String, String> lendJourneysKafkaTemplate(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        Map<String, Object> props = Map.of(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
            ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
            ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
            ProducerConfig.ACKS_CONFIG, "all",
            ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true
        );
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    }

    @Bean
    @Order(1)
    SecurityFilterChain lendJourneysSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> {}))
            .build();
    }

    @Bean
    KafkaAdmin.NewTopics lendJourneyTopics() {
        return new KafkaAdmin.NewTopics(
            TopicBuilder.name("evt.cus.customer.created.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.cus.customer.contact-updated.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.cus.customer.credit-limit-updated.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.cus.customer.credit-reserved.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.cus.customer.credit-released.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.cus.customer.credit-score-updated.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.created.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.approved.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.rejected.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.disbursed.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.payment-made.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.fully-paid.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.cancelled.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.restructured.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.ln.loan.domain-event.v1").partitions(1).replicas(1).build(),
            TopicBuilder.name("evt.pay.payment.failed.v1").partitions(1).replicas(1).build()
        );
    }

    @RestControllerAdvice
    static class JourneyExceptionAdvice {

        @ExceptionHandler({
            LoanNotFoundException.class,
            CustomerNotFoundException.class,
            PaymentNotFoundException.class
        })
        ResponseEntity<Map<String, Object>> handleNotFound(RuntimeException ex, HttpServletRequest request) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody("NOT_FOUND", ex.getMessage(), request));
        }

        @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class
        })
        ResponseEntity<Map<String, Object>> handleValidationError(Exception ex, HttpServletRequest request) {
            String message = ex instanceof MethodArgumentNotValidException validEx
                && !validEx.getBindingResult().getFieldErrors().isEmpty()
                ? validEx.getBindingResult().getFieldErrors().get(0).getDefaultMessage()
                : "Invalid request payload";
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(errorBody("INVALID_REQUEST", message, request));
        }

        @ExceptionHandler(OptimisticLockingFailureException.class)
        ResponseEntity<Map<String, Object>> handleConflict(OptimisticLockingFailureException ex, HttpServletRequest request) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(errorBody("OPTIMISTIC_LOCK_CONFLICT", ex.getMessage(), request));
        }

        @ExceptionHandler({
            IllegalArgumentException.class,
            IllegalStateException.class,
            BusinessException.class
        })
        ResponseEntity<Map<String, Object>> handleBusinessError(RuntimeException ex, HttpServletRequest request) {
            return ResponseEntity.status(422)
                .body(errorBody("BUSINESS_RULE_VIOLATION", ex.getMessage(), request));
        }

        private static Map<String, Object> errorBody(String code, String message, HttpServletRequest request) {
            String interactionId = request != null ? request.getHeader("X-FAPI-Interaction-ID") : null;
            if (interactionId == null || interactionId.isBlank()) {
                interactionId = UUID.randomUUID().toString();
            }
            return Map.of(
                "code", code,
                "message", message != null ? message : code,
                "interactionId", interactionId,
                "timestamp", Instant.now().toString()
            );
        }
    }
}
