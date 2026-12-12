package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CustomerCreditService;
import com.bank.loan.application.LoanManagementService;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanDunningRecordedEvent;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoanDunningHttpJourneyTest {

    private MockMvc mockMvc;
    private InMemoryLoanRepository repository;
    private AtomicReference<Instant> currentClockInstant;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        repository = new InMemoryLoanRepository();
        currentClockInstant = new AtomicReference<>(Instant.now());
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentClockInstant.get();
            }
        };
        LoanManagementService service = LoanManagementService.withClock(
            repository,
            new AllowAllCreditService(),
            mutableClock
        );
        LoanController controller = new LoanController(service);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new LoanControllerExceptionHandler())
            .build();
    }

    @Test
    void dunningHttpJourneyProgressesFromReminderToDefaultAndEnforcesErrorContracts() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/loans")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "customerId": "CUST-LN13-HTTP-1",
                      "principalAmount": 10000.00,
                      "currency": "AED",
                      "annualInterestRate": 8.0,
                      "termInMonths": 12
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String loanId = createdJson.get("loanId").asText();

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", loanId))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/loans/{loanId}/disburse", loanId))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/loans/{loanId}/dunning-status", " ")
                .header("X-FAPI-Interaction-ID", "valid-id-01"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").value("valid-id-01"));

        mockMvc.perform(get("/api/v1/loans/{loanId}/dunning-status", loanId)
                .param("assessmentDate", "bad-date"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
            .andExpect(jsonPath("$.interactionId").isNotEmpty());

        mockMvc.perform(get("/api/v1/loans/{loanId}/dunning-status", loanId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.overdueInstallmentCount").value(0))
            .andExpect(jsonPath("$.daysPastDue").value(0));

        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"REMINDER\",\"notes\":\"  \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"REMINDER\",\"notes\":\"Not overdue yet\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        LocalDate firstInstallmentOverdue10 = LocalDate.now(ZoneOffset.UTC).plusMonths(1).plusDays(10);
        // P1: Read-only assessment counts first missed installment before maturity
        mockMvc.perform(get("/api/v1/loans/{loanId}/dunning-status", loanId)
                .param("assessmentDate", firstInstallmentOverdue10.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.overdueInstallmentCount").value(1))
            .andExpect(jsonPath("$.daysPastDue").value(10));

        // P2: Recording mutating dunning action with a future date must be rejected
        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "assessmentDate": "%s",
                      "action": "DEFAULT_ESCALATION",
                      "notes": "Future escalation attempt"
                    }
                    """.formatted(firstInstallmentOverdue10)))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        currentClockInstant.set(firstInstallmentOverdue10.atStartOfDay(ZoneOffset.UTC).toInstant());
        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "assessmentDate": "%s",
                      "action": "REMINDER",
                      "notes": "10 DPD reminder"
                    }
                    """.formatted(firstInstallmentOverdue10)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.daysPastDue").value(10))
            .andExpect(jsonPath("$.loanStatus").value("DISBURSED"))
            .andExpect(jsonPath("$.action").value("REMINDER"));

        LocalDate firstInstallmentOverdue35 = LocalDate.now(ZoneOffset.UTC).plusMonths(1).plusDays(35);
        currentClockInstant.set(firstInstallmentOverdue35.atStartOfDay(ZoneOffset.UTC).toInstant());
        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "assessmentDate": "%s",
                      "action": "DEFAULT_ESCALATION",
                      "notes": "35 DPD default escalation"
                    }
                    """.formatted(firstInstallmentOverdue35)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.daysPastDue").value(35))
            .andExpect(jsonPath("$.loanStatus").value("DEFAULTED"))
            .andExpect(jsonPath("$.action").value("DEFAULT_ESCALATION"));

        assertThat(repository.recordedEvents)
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanDunningRecordedEvent.class));

        mockMvc.perform(post("/api/v1/loans/{loanId}/dunning", loanId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "assessmentDate": "%s",
                      "action": "REMINDER",
                      "notes": "Already defaulted"
                    }
                    """.formatted(firstInstallmentOverdue35)))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        mockMvc.perform(get("/api/v1/loans/{loanId}/dunning-status", "LOAN-UNKNOWN"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    static class AllowAllCreditService implements CustomerCreditService {
        @Override
        public boolean hasAvailableCredit(CustomerId customerId, Money amount) {
            return true;
        }

        @Override
        public boolean reserveCredit(CustomerId customerId, Money amount) {
            return true;
        }

        @Override
        public boolean releaseCredit(CustomerId customerId, Money amount) {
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
            return store.values().stream().filter(l -> l.getCustomerId().equals(customerId)).toList();
        }

        @Override
        public List<Loan> findByStatus(LoanStatus status) {
            return store.values().stream().filter(l -> l.getStatus() == status).toList();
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
