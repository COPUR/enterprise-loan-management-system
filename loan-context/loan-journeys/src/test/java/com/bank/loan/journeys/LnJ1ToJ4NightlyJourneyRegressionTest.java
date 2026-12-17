package com.bank.loan.journeys;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("nightly-lend")
@SpringBootTest(
    classes = LendJourneysApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
class LnJ1ToJ4NightlyJourneyRegressionTest extends AbstractLendJourneyContainersTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .apply(springSecurity())
            .build();
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void lnJ1WalletTopUpAndCreditLimitUpdate() throws Exception {
        String email = "j1-" + UUID.randomUUID() + "@example.com";
        String createCustomerBody = """
            {
              "firstName": "Amina",
              "lastName": "AlMansoori",
              "email": "%s",
              "phoneNumber": "+971500000001",
              "initialCreditLimit": 50000.00,
              "currency": "AED"
            }
            """.formatted(email);

        mockMvc.perform(post("/api/v1/customers")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(createCustomerBody))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/customers")
                .with(csrf())
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createCustomerBody))
            .andExpect(status().isForbidden());

        MvcResult created = mockMvc.perform(post("/api/v1/customers")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createCustomerBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.creditLimit").value(50000.00))
            .andReturn();

        String customerId = objectMapper.readTree(created.getResponse().getContentAsString()).get("customerId").asText();

        String topUpBody = """
            {
              "amount": 120000.00,
              "currency": "AED"
            }
            """;

        mockMvc.perform(put("/api/v1/customers/{customerId}/credit-limit", customerId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(topUpBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.creditLimit").value(120000.00))
            .andExpect(jsonPath("$.availableCredit").value(120000.00));

        BigDecimal storedLimit = jdbcTemplate.queryForObject(
            "SELECT credit_limit FROM customer_service.customers WHERE customer_id = ?",
            BigDecimal.class,
            customerId
        );
        assertThat(storedLimit).isEqualByComparingTo("120000.00");

        awaitKafkaEvent("evt.cus.customer.credit-limit-updated.v1", customerId);
    }

    @Test
    void lnJ2InstantLoanOriginationAndDisbursement() throws Exception {
        String customerId = createCustomerWithLimit("j2-" + UUID.randomUUID() + "@example.com", "80000.00");
        String loanId = originateLoan(customerId, "24000.00", "6.0", 12);

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISBURSED"));

        String persistedStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_service.loans WHERE loan_id = ?",
            String.class,
            loanId
        );
        assertThat(persistedStatus).isEqualTo("DISBURSED");

        awaitKafkaEvent("evt.ln.loan.disbursed.v1", loanId);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Integer inboxCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM customer_service.event_inbox WHERE consumer_group = 'customer-credit-v1'",
                Integer.class
            );
            assertThat(inboxCount).isNotNull().isPositive();
        });
    }

    @Test
    void lnJ3LoanRepaymentAndFullPayoffWithPaymentSettlement() throws Exception {
        String customerId = createCustomerWithLimit("j3-" + UUID.randomUUID() + "@example.com", "90000.00");
        String loanId = originateApproveAndDisburseLoan(customerId, "12000.00", "5.0", 12);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            BigDecimal reservedCredit = jdbcTemplate.queryForObject(
                "SELECT used_credit FROM customer_service.customers WHERE customer_id = ?",
                BigDecimal.class,
                customerId
            );
            assertThat(reservedCredit).isEqualByComparingTo("12000.00");
        });

        String settlementRequest = """
            {
              "customerId": "%s",
              "fromAccountId": "ACC-11111111",
              "toAccountId": "ACC-22222222",
              "amount": 5000.00,
              "currency": "AED",
              "paymentType": "LOAN_PAYMENT",
              "description": "Loan settlement payment"
            }
            """.formatted(customerId);

        MvcResult paymentCreated = mockMvc.perform(post("/api/v1/payments")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(settlementRequest))
            .andExpect(status().isCreated())
            .andReturn();
        String paymentId = objectMapper.readTree(paymentCreated.getResponse().getContentAsString()).get("paymentId").asText();

        mockMvc.perform(post("/api/v1/payments/{paymentId}/confirm", paymentId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/payments", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "amount": 5000.00,
                      "currency": "AED"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.outstandingBalance").value(7000.00));

        mockMvc.perform(post("/api/v1/loans/{loanId}/payments", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "amount": 7000.00,
                      "currency": "AED"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FULLY_PAID"))
            .andExpect(jsonPath("$.outstandingBalance").value(0.00));

        awaitKafkaEvent("evt.ln.loan.fully-paid.v1", loanId);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            BigDecimal usedCredit = jdbcTemplate.queryForObject(
                "SELECT used_credit FROM customer_service.customers WHERE customer_id = ?",
                BigDecimal.class,
                customerId
            );
            assertThat(usedCredit).isEqualByComparingTo("0.00");
        });
    }

    @Test
    void lnJ4LoanRestructuringAndFailureCompensation() throws Exception {
        String customerId = createCustomerWithLimit("j4-" + UUID.randomUUID() + "@example.com", "150000.00");
        String loanId = originateApproveAndDisburseLoan(customerId, "36000.00", "7.5", 12);

        mockMvc.perform(post("/api/v1/loans/{loanId}/payments", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "amount": 6000.00,
                      "currency": "AED"
                    }
                    """))
            .andExpect(status().isOk());

        String invalidTermBody = """
            {
              "annualInterestRate": 5.25,
              "termMonths": 3,
              "reason": "Too short term"
            }
            """;

        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"termMonths\": 24, \"reason\": \"Missing rate\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").isNotEmpty());

        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidTermBody))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/cancel", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Cannot cancel after disburse\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        String statusBeforeRestructure = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_service.loans WHERE loan_id = ?",
            String.class,
            loanId
        );
        assertThat(statusBeforeRestructure).isEqualTo("DISBURSED");

        String restructureBody = """
            {
              "annualInterestRate": 5.25,
              "termMonths": 24,
              "reason": "Nightly J4 restructuring plan"
            }
            """;

        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(restructureBody))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(restructureBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESTRUCTURED"))
            .andExpect(jsonPath("$.termInMonths").value(24))
            .andExpect(jsonPath("$.outstandingBalance").value(30000.00))
            .andExpect(jsonPath("$.monthlyPayment").value(org.hamcrest.Matchers.lessThan(1400.00)));

        String persistedStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM loan_service.loans WHERE loan_id = ?",
            String.class,
            loanId
        );
        assertThat(persistedStatus).isEqualTo("RESTRUCTURED");

        awaitKafkaEvent("evt.ln.loan.restructured.v1", loanId);

        mockMvc.perform(get("/api/v1/loans/{loanId}", loanId)
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESTRUCTURED"))
            .andExpect(jsonPath("$.monthlyPayment").value(org.hamcrest.Matchers.lessThan(1400.00)));
    }

    private String createCustomerWithLimit(String email, String limit) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/customers")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firstName": "Omar",
                      "lastName": "AlHashimi",
                      "email": "%s",
                      "phoneNumber": "+971500000099",
                      "initialCreditLimit": %s,
                      "currency": "AED"
                    }
                    """.formatted(email, limit)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("customerId").asText();
    }

    private String originateLoan(String customerId, String amount, String rate, int term) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/loans")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "%s",
                      "principalAmount": %s,
                      "currency": "AED",
                      "annualInterestRate": %s,
                      "termInMonths": %d
                    }
                    """.formatted(customerId, amount, rate, term)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(created.getResponse().getContentAsString()).get("loanId").asText();
    }

    private String originateApproveAndDisburseLoan(String customerId, String amount, String rate, int term) throws Exception {
        String loanId = originateLoan(customerId, amount, rate, term);
        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER"))))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", loanId)
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER"))))
            .andExpect(status().isOk());
        return loanId;
    }

    private void awaitKafkaEvent(String topic, String expectedEntityId) {
        Map<String, Object> props = Map.of(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
            ConsumerConfig.GROUP_ID_CONFIG, "nightly-verifier-" + UUID.randomUUID(),
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()
        );
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(400));
                boolean matched = false;
                for (ConsumerRecord<String, String> record : records) {
                    if (expectedEntityId.equals(record.key()) || record.value().contains(expectedEntityId)) {
                        JsonNode node = objectMapper.readTree(record.value());
                        assertThat(node.toString()).contains(expectedEntityId);
                        matched = true;
                        break;
                    }
                }
                assertThat(matched)
                    .as("Expected Kafka event on topic %s for %s", topic, expectedEntityId)
                    .isTrue();
            });
        }
    }
}
