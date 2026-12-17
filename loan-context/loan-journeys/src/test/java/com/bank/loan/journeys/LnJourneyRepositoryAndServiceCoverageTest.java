package com.bank.loan.journeys;

import com.bank.loan.application.LoanManagementService;
import com.bank.loan.application.dto.CreateLoanRequest;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.domain.InstallmentStatus;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanInstallment;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.LoanTerm;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
    classes = LendJourneysApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
class LnJourneyRepositoryAndServiceCoverageTest extends AbstractLendJourneyContainersTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private LoanRepository loanRepository;

    @Autowired
    private LoanManagementService loanManagementService;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .apply(springSecurity())
            .build();
    }

    @Test
    void repositoryQueriesRejectCancelAndBusinessValidationErrorsAreHandled() throws Exception {
        String email = "cov-" + UUID.randomUUID() + "@example.com";
        MvcResult customerRes = mockMvc.perform(post("/api/v1/customers")
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("banker-01")).authorities(new SimpleGrantedAuthority("ROLE_BANKER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firstName": "Zayed",
                      "lastName": "AlNahyan",
                      "email": "%s",
                      "phoneNumber": "+971500000077",
                      "initialCreditLimit": 75000.00,
                      "currency": "AED"
                    }
                    """.formatted(email)))
            .andExpect(status().isCreated())
            .andReturn();
        String customerId = objectMapper.readTree(customerRes.getResponse().getContentAsString()).get("customerId").asText();

        LoanResponse rejected = loanManagementService.createLoanApplication(
            new CreateLoanRequest(customerId, new BigDecimal("5000.00"), "AED", new BigDecimal("5.5"), 12)
        );
        mockMvc.perform(post("/api/v1/loans/{loanId}/reject", rejected.loanId())
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Policy threshold\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        LoanResponse cancelled = loanManagementService.createLoanApplication(
            new CreateLoanRequest(customerId, new BigDecimal("6000.00"), "AED", new BigDecimal("5.5"), 12)
        );
        mockMvc.perform(post("/api/v1/loans/{loanId}/cancel", cancelled.loanId())
                .with(csrf())
                .with(jwt().jwt(j -> j.subject(customerId)).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Customer withdrawal\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/loans/{loanId}/approve", cancelled.loanId())
                .with(csrf())
                .with(jwt().jwt(j -> j.subject("officer-01")).authorities(new SimpleGrantedAuthority("ROLE_LOAN_OFFICER"))))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        assertThat(loanRepository.existsById(LoanId.of(rejected.loanId()))).isTrue();
        assertThat(loanRepository.findByCustomerId(CustomerId.of(customerId))).hasSizeGreaterThanOrEqualTo(2);
        assertThat(loanRepository.findByStatus(LoanStatus.REJECTED))
            .extracting(l -> l.getId().getValue())
            .contains(rejected.loanId());
        assertThat(loanRepository.findOverdueLoans()).isEmpty();

        Loan toDelete = loanRepository.findById(LoanId.of(rejected.loanId())).orElseThrow();
        loanRepository.delete(toDelete);
        assertThat(loanRepository.existsById(LoanId.of(rejected.loanId()))).isFalse();
    }

    @Test
    void repositoryEnforcesOptimisticLockingAndPreservesInstallmentPayments() {
        Loan aggregate = Loan.createWithInstallments(
            LoanId.of("LOAN-OPT-" + UUID.randomUUID()),
            CustomerId.of("CUST-OPT-" + UUID.randomUUID()),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("6.0")),
            LoanTerm.ofMonths(12)
        );
        aggregate.approve();
        aggregate.disburse();
        LoanInstallment first = aggregate.getInstallments().get(0);
        first.makePayment(first.getAmount());
        loanRepository.save(aggregate);

        Loan writerA = loanRepository.findById(aggregate.getId()).orElseThrow();
        Loan writerB = loanRepository.findById(aggregate.getId()).orElseThrow();

        assertThat(writerA.getInstallments().get(0).getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(writerA.getInstallments().get(0).getPaidAmount()).isEqualTo(first.getAmount());
        assertThat(writerA.getInstallments().get(0).getPaidDate()).isNotNull();

        writerA.makePayment(Money.aed(new BigDecimal("1000.00")));
        loanRepository.save(writerA);

        writerB.makePayment(Money.aed(new BigDecimal("500.00")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> loanRepository.save(writerB))
            .isInstanceOf(OptimisticLockingFailureException.class);
    }
}
