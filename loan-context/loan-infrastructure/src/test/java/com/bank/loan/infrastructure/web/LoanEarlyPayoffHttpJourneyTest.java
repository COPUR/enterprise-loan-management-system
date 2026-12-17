package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanEarlyPayoffExecutedEvent;
import com.bank.loan.domain.LoanFullyPaidEvent;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.VerifiedEarlyPayoffPayment;
import com.bank.loan.infrastructure.external.EarlyPayoffPaymentVerificationAdapter;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoanEarlyPayoffHttpJourneyTest {

    private MockMvc mockMvc;
    private InMemoryLoanRepository repository;
    private TrackingCreditService creditService;
    private EarlyPayoffPaymentVerificationAdapter paymentVerificationAdapter;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLoanRepository();
        creditService = new TrackingCreditService();
        paymentVerificationAdapter = new EarlyPayoffPaymentVerificationAdapter();
        LoanManagementService service = new LoanManagementService(
            repository,
            creditService,
            paymentVerificationAdapter
        );
        LoanController controller = new LoanController(service);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .build();
    }

    @Test
    void earlyPayoffHttpJourneyQuotesSettlesReleasesCreditAndUsesProductionExceptionHandler() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN12-HTTP-1",
                      "principalAmount": 12000.00,
                      "currency": "AED",
                      "annualInterestRate": 9.0,
                      "termInMonths": 12
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String loanId = createdJson.get("loanId").asText();

        mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", loanId)
                .header("X-FAPI-Interaction-ID", "int-ln12-422-pre"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.interactionId").value("int-ln12-422-pre"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", loanId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISBURSED"));

        assertThat(creditService.reservedAmount).isEqualTo(Money.aed(new BigDecimal("12000.00")));

        mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", loanId)
                .param("quoteDate", "not-a-valid-date"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").isNotEmpty());

        mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", loanId)
                .param("quoteDate", LocalDate.now().minusDays(10).toString()))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        LocalDate quoteDate = LocalDate.now().plusDays(45);
        MvcResult day30Result = mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", loanId)
                .param("quoteDate", LocalDate.now().plusDays(30).toString()))
            .andExpect(status().isOk())
            .andReturn();
        BigDecimal day30Interest = objectMapper.readTree(day30Result.getResponse().getContentAsString())
            .get("accruedInterest").decimalValue();

        MvcResult quoteResult = mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", loanId)
                .param("quoteDate", quoteDate.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loanId").value(loanId))
            .andExpect(jsonPath("$.currency").value("AED"))
            .andExpect(jsonPath("$.outstandingPrincipal").value(12000.00))
            .andExpect(jsonPath("$.accruedInterest").value(org.hamcrest.Matchers.greaterThan(day30Interest.doubleValue())))
            .andExpect(jsonPath("$.projectedInterestSavings").value(org.hamcrest.Matchers.greaterThan(0.0)))
            .andExpect(jsonPath("$.totalPayoffAmount").value(org.hamcrest.Matchers.greaterThan(12000.0)))
            .andReturn();
        BigDecimal totalPayoffAmount = objectMapper.readTree(quoteResult.getResponse().getContentAsString())
            .get("totalPayoffAmount").decimalValue();

        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{bad-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        // Must reject settlement without paymentReference
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"settlementDate\":\"" + quoteDate + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(creditService.releasedAmount).isNull();

        // Must reject fabricated/unverified paymentReference even if caller supplies matching amount and earlier date
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "settlementDate": "%s",
                      "paymentAmount": %s,
                      "currency": "AED",
                      "paymentReference": "PAY-LN12-FABRICATED"
                    }
                    """.formatted(LocalDate.now(), totalPayoffAmount)))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        assertThat(creditService.releasedAmount).isNull();

        // Must reject uncompleted payment record
        paymentVerificationAdapter.registerPayment(new VerifiedEarlyPayoffPayment(
            "PAY-LN12-PENDING",
            LoanId.of(loanId),
            CustomerId.of("CUST-LN12-HTTP-1"),
            Money.aed(totalPayoffAmount),
            quoteDate,
            false
        ));
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentReference\":\"PAY-LN12-PENDING\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        assertThat(creditService.releasedAmount).isNull();

        // Must reject completed underpayment without settling loan or releasing reserved credit
        paymentVerificationAdapter.registerPayment(new VerifiedEarlyPayoffPayment(
            "PAY-LN12-UNDERPAID",
            LoanId.of(loanId),
            CustomerId.of("CUST-LN12-HTTP-1"),
            Money.aed(new BigDecimal("5000.00")),
            quoteDate,
            true
        ));
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "settlementDate": "%s",
                      "paymentAmount": %s,
                      "currency": "AED",
                      "paymentReference": "PAY-LN12-UNDERPAID"
                    }
                    """.formatted(LocalDate.now(), totalPayoffAmount)))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        assertThat(creditService.releasedAmount).isNull();

        // Verified completed payment settles using authoritative payment record's date and amount (even if caller sends cheaper date)
        paymentVerificationAdapter.registerPayment(new VerifiedEarlyPayoffPayment(
            "PAY-LN12-CONFIRMED-1",
            LoanId.of(loanId),
            CustomerId.of("CUST-LN12-HTTP-1"),
            Money.aed(totalPayoffAmount),
            quoteDate,
            true
        ));
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "settlementDate": "%s",
                      "paymentAmount": 1.00,
                      "currency": "AED",
                      "paymentReference": "PAY-LN12-CONFIRMED-1"
                    }
                    """.formatted(LocalDate.now())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FULLY_PAID"))
            .andExpect(jsonPath("$.outstandingBalance").value(0.00));

        assertThat(creditService.releasedAmount).isEqualTo(Money.aed(new BigDecimal("12000.00")));
        assertThat(repository.recordedEvents)
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanFullyPaidEvent.class))
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanEarlyPayoffExecutedEvent.class);
                LoanEarlyPayoffExecutedEvent payoffEvent = (LoanEarlyPayoffExecutedEvent) e;
                assertThat(payoffEvent.getSettlementDate()).isEqualTo(quoteDate);
                assertThat(payoffEvent.getTotalPayoffAmount().getAmount()).isEqualByComparingTo(totalPayoffAmount);
            });

        // Replay of the same paymentReference must be rejected on this loan or another loan
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentReference\":\"PAY-LN12-CONFIRMED-1\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        MvcResult secondLoanRes = mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN12-HTTP-1",
                      "principalAmount": 12000.00,
                      "currency": "AED",
                      "annualInterestRate": 9.0,
                      "termInMonths": 12
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        String secondLoanId = objectMapper.readTree(secondLoanRes.getResponse().getContentAsString())
            .get("loanId").asText();
        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", secondLoanId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", secondLoanId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/loans/{loanId}/early-payoff", secondLoanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentReference\":\"PAY-LN12-CONFIRMED-1\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        mockMvc.perform(get("/api/v1/loans/{loanId}/early-payoff-quote", "LOAN-UNKNOWN"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.interactionId").isNotEmpty());
    }

    static class TrackingCreditService implements CustomerCreditService {
        Money reservedAmount;
        Money releasedAmount;

        @Override
        public boolean hasAvailableCredit(CustomerId customerId, Money amount) {
            return true;
        }

        @Override
        public boolean reserveCredit(CustomerId customerId, Money amount) {
            this.reservedAmount = amount;
            return true;
        }

        @Override
        public boolean releaseCredit(CustomerId customerId, Money amount) {
            this.releasedAmount = amount;
            return true;
        }

        @Override
        public Money getAvailableCredit(CustomerId customerId) {
            return Money.aed(new BigDecimal("100000.00"));
        }
    }

    static class InMemoryLoanRepository implements LoanRepository {
        private final Map<LoanId, Loan> store = new ConcurrentHashMap<>();
        final List<DomainEvent> recordedEvents = new ArrayList<>();

        @Override
        public Loan save(Loan loan) {
            recordedEvents.addAll(loan.getDomainEvents());
            store.put(loan.getId(), loan);
            return loan;
        }

        @Override
        public Optional<Loan> findById(LoanId loanId) {
            return Optional.ofNullable(store.get(loanId));
        }

        @Override
        public List<Loan> findByCustomerId(CustomerId customerId) {
            return store.values().stream()
                .filter(l -> l.getCustomerId().equals(customerId))
                .toList();
        }

        @Override
        public List<Loan> findByStatus(LoanStatus status) {
            return store.values().stream()
                .filter(l -> l.getStatus() == status)
                .toList();
        }

        @Override
        public boolean existsById(LoanId loanId) {
            return store.containsKey(loanId);
        }

        @Override
        public void delete(Loan loan) {
            store.remove(loan.getId());
        }

        @Override
        public List<Loan> findOverdueLoans() {
            return store.values().stream().filter(Loan::isOverdue).toList();
        }
    }
}
