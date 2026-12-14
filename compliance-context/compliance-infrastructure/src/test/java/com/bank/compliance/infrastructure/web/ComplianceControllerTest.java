package com.bank.compliance.infrastructure.web;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.port.in.ComplianceScreeningUseCase;
import com.bank.compliance.domain.port.in.TieredComplianceOutcome;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ComplianceControllerTest {

    private ComplianceScreeningUseCase screeningUseCase;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        screeningUseCase = mock(ComplianceScreeningUseCase.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new ComplianceController(screeningUseCase)).build();
    }

    @Test
    void shouldScreenComplianceViaTieredUseCasePortWithTraceparent() throws Exception {
        ComplianceResult result = ComplianceResult.create("TX-1", "C1", ComplianceDecision.REVIEW, List.of("PEP_HIGH_VALUE_REVIEW"));
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        when(screeningUseCase.screenTiered(any(ComplianceScreeningCommand.class), eq(traceparent)))
                .thenReturn(new TieredComplianceOutcome(
                        result,
                        ComplianceCheckTier.ELEVATED_SYNCHRONOUS,
                        true,
                        List.of("PEP_PERIODIC_ENRICHMENT_AUDIT", "ENHANCED_DUE_DILIGENCE_REPORT")
                ));

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .header("traceparent", traceparent)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-1","customerId":"C1","amount":12000,"sanctionsHit":false,"kycVerified":true,"pep":true}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionId").value("TX-1"))
                .andExpect(jsonPath("$.decision").value("REVIEW"));

        verify(screeningUseCase).screenTiered(any(ComplianceScreeningCommand.class), eq(traceparent));
        verify(screeningUseCase, never()).screen(any());
    }

    @Test
    void shouldRouteScreenRequestWithoutTraceparentThroughTieredUseCasePort() throws Exception {
        ComplianceResult result = ComplianceResult.create("TX-1B", "C1", ComplianceDecision.PASS, List.of("COMPLIANT"));
        when(screeningUseCase.screenTiered(any(ComplianceScreeningCommand.class), isNull()))
                .thenReturn(new TieredComplianceOutcome(
                        result,
                        ComplianceCheckTier.ASYNC_OFFLOAD,
                        true,
                        List.of("REGULATORY_BEHAVIORAL_ANALYTICS")
                ));

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-1B","customerId":"C1","amount":250,"sanctionsHit":false,"kycVerified":true,"pep":false}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionId").value("TX-1B"))
                .andExpect(jsonPath("$.decision").value("PASS"));

        verify(screeningUseCase).screenTiered(any(ComplianceScreeningCommand.class), isNull());
    }

    @Test
    void shouldFindComplianceByTransactionId() throws Exception {
        ComplianceResult result = ComplianceResult.create("TX-2", "C1", ComplianceDecision.PASS, List.of("COMPLIANT"));
        when(screeningUseCase.findByTransactionId("TX-2")).thenReturn(Optional.of(result));
        when(screeningUseCase.findByTransactionId("TX-404")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/compliance/screenings/TX-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value("TX-2"));

        mockMvc.perform(get("/api/v1/compliance/screenings/TX-404"))
                .andExpect(status().isNotFound());
    }
}
