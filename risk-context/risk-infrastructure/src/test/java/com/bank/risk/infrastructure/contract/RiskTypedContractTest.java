package com.bank.risk.infrastructure.contract;

import com.bank.risk.application.RiskAssessmentService;
import com.bank.risk.application.dto.EvaluateRiskRequest;
import com.bank.risk.domain.RiskAssessment;
import com.bank.risk.domain.RiskDecision;
import com.bank.risk.domain.command.RiskEvaluationCommand;
import com.bank.risk.infrastructure.config.RiskTypedContractConfiguration;
import com.bank.risk.infrastructure.web.RiskController;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RiskTypedContractTest {

    @Test
    void shouldAcceptValidTypedContractAndRejectUnknownFieldsOrNullPrimitives() throws Exception {
        RiskAssessmentService service = mock(RiskAssessmentService.class);
        when(service.assess(any(RiskEvaluationCommand.class)))
                .thenReturn(RiskAssessment.create("TX-RSK-1", new BigDecimal("250"), "AED", 20, RiskDecision.ALLOW, List.of("LOW_RISK")));

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RiskController(service))
                .setMessageConverters(RiskTypedContractConfiguration.strictJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/v1/risk/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-RSK-1","amount":250,"currency":"AED","highRiskCountry":false,"velocityScore":10}
                        """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/risk/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-RSK-2","amount":250,"currency":"AED","highRiskCountry":false,"velocityScore":10,"unexpectedField":"drift"}
                        """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/risk/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-RSK-3","amount":250,"currency":"AED","highRiskCountry":null,"velocityScore":10}
                        """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/risk/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-DUP-1","transactionId":"TX-DUP-2","amount":250,"currency":"AED","highRiskCountry":false,"velocityScore":10}
                        """))
                .andExpect(status().isBadRequest());

        var parsed = RiskTypedContractConfiguration.strictContractObjectMapper()
                .readValue("""
                        {"transactionId":"TX-RSK-4","amount":300,"currency":"AED","highRiskCountry":false,"velocityScore":15}
                        """, EvaluateRiskRequest.class);
        assertThat(parsed.transactionId()).isEqualTo("TX-RSK-4");
        verify(service).assess(any(RiskEvaluationCommand.class));
        verifyNoMoreInteractions(service);
    }
}
