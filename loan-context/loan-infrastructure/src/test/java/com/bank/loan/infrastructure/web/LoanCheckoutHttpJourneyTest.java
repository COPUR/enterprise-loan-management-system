package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.ShoppingLoanCheckoutCreatedEvent;
import com.bank.loan.infrastructure.external.JpaCheckoutIdempotencyAdapter;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoanCheckoutHttpJourneyTest {

    private MockMvc mockMvc;
    private InMemoryLoanRepository repository;
    private BoundedCreditService creditService;
    private LoanManagementService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLoanRepository();
        creditService = new BoundedCreditService(new BigDecimal("20000.00"));
        service = new LoanManagementService(
            repository,
            creditService,
            new JpaCheckoutIdempotencyAdapter()
        );
        LoanController controller = new LoanController(service);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .build();
    }

    @Test
    void checkoutHttpJourneyEnforcesTermCapIdempotencyCreditReservationAndErrors() throws Exception {
        // Missing Idempotency-Key returns 400 INVALID_REQUEST
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("X-FAPI-Interaction-ID", "int-ln07-400-idem")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 5000.00,
                      "currency": "AED",
                      "annualInterestRate": 10.0,
                      "termInMonths": 24,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-101",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").value("int-ln07-400-idem"));

        // Term > 36 months returns 400 INVALID_REQUEST
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-bad-term")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 5000.00,
                      "currency": "AED",
                      "annualInterestRate": 10.0,
                      "termInMonths": 48,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-101",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        // Over credit limit returns 422 BUSINESS_RULE_VIOLATION
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-overlimit")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 50000.00,
                      "currency": "AED",
                      "annualInterestRate": 10.0,
                      "termInMonths": 24,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-102",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        String validBody = """
            {
              "customerId": "CUST-LN07-HTTP-1",
              "principalAmount": 6000.00,
              "currency": "AED",
              "annualInterestRate": 11.0,
              "termInMonths": 36,
              "merchantId": "MERCHANT-HEPSI",
              "orderId": "ORDER-103",
              "lenderId": "LENDER-PARTNER-1"
            }
            """;

        MvcResult createdRes = mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-ok-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("CREATED"))
            .andExpect(jsonPath("$.termInMonths").value(36))
            .andExpect(jsonPath("$.outstandingBalance").value(6000.00))
            .andReturn();
        JsonNode firstJson = objectMapper.readTree(createdRes.getResponse().getContentAsString());

        // Idempotent replay with same key & payload returns same loanId and does not reserve credit twice
        MvcResult replayRes = mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-ok-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody))
            .andExpect(status().isCreated())
            .andReturn();
        JsonNode replayJson = objectMapper.readTree(replayRes.getResponse().getContentAsString());
        assertThat(replayJson.get("loanId").asText()).isEqualTo(firstJson.get("loanId").asText());
        assertThat(creditService.reserveCount).isEqualTo(1);
        assertThat(repository.recordedEvents)
            .anySatisfy(e -> assertThat(e).isInstanceOf(ShoppingLoanCheckoutCreatedEvent.class));

        // Conflicting payload with same Idempotency-Key returns 422
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-ok-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 7000.00,
                      "currency": "AED",
                      "annualInterestRate": 11.0,
                      "termInMonths": 36,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-103",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        // Scale-testing I/O budget: <= 1 credit check, <= 1 credit reserve, <= 1 save, < 100ms
        int savesBefore = repository.saveCount;
        int checksBefore = creditService.checkCount;
        int reservesBefore = creditService.reserveCount;
        long startNanos = System.nanoTime();
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-budget-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 3000.00,
                      "currency": "AED",
                      "annualInterestRate": 9.5,
                      "termInMonths": 12,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-104",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().isCreated());
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(creditService.checkCount - checksBefore).isLessThanOrEqualTo(1);
        assertThat(creditService.reserveCount - reservesBefore).isLessThanOrEqualTo(1);
        assertThat(repository.saveCount - savesBefore).isLessThanOrEqualTo(1);
        assertThat(elapsedMs).isLessThan(100L);

        // Feature-flag kill switch returns HTTP 503 FEATURE_DISABLED
        service.setCheckoutEnabled(false);
        mockMvc.perform(post("/api/v1/loans/checkout")
                .header("Idempotency-Key", "idem-ln07-kill-switch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN07-HTTP-1",
                      "principalAmount": 3000.00,
                      "currency": "AED",
                      "annualInterestRate": 9.5,
                      "termInMonths": 12,
                      "merchantId": "MERCHANT-HEPSI",
                      "orderId": "ORDER-105",
                      "lenderId": "LENDER-PARTNER-1"
                    }
                    """))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("FEATURE_DISABLED"));
    }

    static class BoundedCreditService implements CustomerCreditService {
        private final BigDecimal limit;
        int checkCount = 0;
        int reserveCount = 0;

        BoundedCreditService(BigDecimal limit) {
            this.limit = limit;
        }

        @Override
        public boolean hasAvailableCredit(CustomerId customerId, Money amount) {
            checkCount++;
            return amount.getAmount().compareTo(limit) <= 0;
        }

        @Override
        public boolean reserveCredit(CustomerId customerId, Money amount) {
            reserveCount++;
            return amount.getAmount().compareTo(limit) <= 0;
        }

        @Override
        public boolean releaseCredit(CustomerId customerId, Money amount) {
            return true;
        }

        @Override
        public Money getAvailableCredit(CustomerId customerId) {
            return Money.aed(limit);
        }
    }

    static class InMemoryLoanRepository implements LoanRepository {
        private final Map<LoanId, Loan> store = new ConcurrentHashMap<>();
        final List<DomainEvent> recordedEvents = new ArrayList<>();
        int saveCount = 0;

        @Override
        public Loan save(Loan loan) {
            saveCount++;
            recordedEvents.addAll(loan.getDomainEvents());
            loan.clearDomainEvents();
            store.put(loan.getId(), loan);
            return loan;
        }

        @Override
        public Optional<Loan> findById(LoanId loanId) { return Optional.ofNullable(store.get(loanId)); }

        @Override
        public List<Loan> findByCustomerId(CustomerId customerId) { return List.of(); }

        @Override
        public List<Loan> findByStatus(LoanStatus status) { return List.of(); }

        @Override
        public boolean existsById(LoanId loanId) { return store.containsKey(loanId); }

        @Override
        public void delete(Loan loan) { store.remove(loan.getId()); }

        @Override
        public List<Loan> findOverdueLoans() { return List.of(); }
    }
}
