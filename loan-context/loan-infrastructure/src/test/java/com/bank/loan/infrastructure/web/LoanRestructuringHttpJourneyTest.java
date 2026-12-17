package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanRestructuredEvent;
import com.bank.loan.domain.LoanStatus;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoanRestructuringHttpJourneyTest {

    private MockMvc mockMvc;
    private InMemoryLoanRepository repository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLoanRepository();
        LoanManagementService service = new LoanManagementService(repository, new AllowAllCreditService());
        LoanController controller = new LoanController(service);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .build();
    }

    @Test
    void restructuringHttpJourneyValidatesStateApprovalRebuildsScheduleAndAcceptsSubsequentPayment() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN14-HTTP-1",
                      "principalAmount": 12000.00,
                      "currency": "AED",
                      "annualInterestRate": 10.0,
                      "termInMonths": 12
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String loanId = createdJson.get("loanId").asText();

        // Missing Idempotency-Key returns 400 Bad Request
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("X-FAPI-Interaction-ID", "int-ln14-400-no-idem")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 24,
                      "newAnnualInterestRate": 7.50,
                      "reason": "Missing idempotency key",
                      "approvedBy": "LOAN_OFFICER_1"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        // Pre-disbursement loan cannot be restructured
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-pre")
                .header("X-FAPI-Interaction-ID", "int-ln14-422-pre")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 24,
                      "newAnnualInterestRate": 7.50,
                      "reason": "Early hardship",
                      "approvedBy": "LOAN_OFFICER_1"
                    }
                    """))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
            .andExpect(jsonPath("$.interactionId").value("int-ln14-422-pre"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", loanId)).andExpect(status().isOk());

        // Invalid term bound fails Bean Validation (400)
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-bad-term")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 3,
                      "newAnnualInterestRate": 7.50,
                      "reason": "Term below minimum",
                      "approvedBy": "LOAN_OFFICER_1"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        // Missing human approval fails (422) when unauthenticated
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-no-auth")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 24,
                      "newAnnualInterestRate": 7.50,
                      "reason": "Missing officer approval"
                    }
                    """))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        LocalDate restructureDate = LocalDate.now().plusDays(15);
        String restructureBody = """
            {
              "newTermInMonths": 24,
              "newAnnualInterestRate": 7.00,
              "restructureDate": "%s",
              "reason": "Approved hardship rescheduling",
              "approvedBy": "LOAN_OFFICER_42"
            }
            """.formatted(restructureDate);
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-success")
                .contentType(MediaType.APPLICATION_JSON)
                .content(restructureBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESTRUCTURED"))
            .andExpect(jsonPath("$.termInMonths").value(24))
            .andExpect(jsonPath("$.annualInterestRate").value(7.00))
            .andExpect(jsonPath("$.outstandingBalance").value(12000.00));

        // Duplicate retry with same Idempotency-Key replays stored response without emitting a second event
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-success")
                .contentType(MediaType.APPLICATION_JSON)
                .content(restructureBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RESTRUCTURED"))
            .andExpect(jsonPath("$.termInMonths").value(24));

        assertThat(repository.recordedEvents.stream().filter(LoanRestructuredEvent.class::isInstance).count())
            .isEqualTo(1);

        // Reusing same Idempotency-Key with mismatched body returns 422
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", loanId)
                .header("Idempotency-Key", "idem-ln14-success")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 36,
                      "newAnnualInterestRate": 7.00,
                      "restructureDate": "%s",
                      "reason": "Conflicting payload",
                      "approvedBy": "LOAN_OFFICER_42"
                    }
                    """.formatted(restructureDate)))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        assertThat(repository.recordedEvents)
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanRestructuredEvent.class);
                LoanRestructuredEvent event = (LoanRestructuredEvent) e;
                assertThat(event.getApprovedBy()).isEqualTo("LOAN_OFFICER_42");
                assertThat(event.getNewTerm().getMonths()).isEqualTo(24);
            });

        // Restructured loan continues accepting scheduled payments
        mockMvc.perform(post("/api/v1/loans/{loanId}/payments", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "amount": 1000.00,
                      "currency": "AED"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.outstandingBalance").value(11000.00));

        // Unknown loan returns 404
        mockMvc.perform(post("/api/v1/loans/{loanId}/restructure", "LOAN-UNKNOWN")
                .header("Idempotency-Key", "key-404")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTermInMonths": 24,
                      "newAnnualInterestRate": 7.00,
                      "reason": "Missing loan",
                      "approvedBy": "LOAN_OFFICER_42"
                    }
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    static class AllowAllCreditService implements CustomerCreditService {
        @Override
        public boolean hasAvailableCredit(CustomerId customerId, Money amount) { return true; }

        @Override
        public boolean reserveCredit(CustomerId customerId, Money amount) { return true; }

        @Override
        public boolean releaseCredit(CustomerId customerId, Money amount) { return true; }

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
