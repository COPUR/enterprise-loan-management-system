package com.bank.compliance.infrastructure.contract;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.application.dto.ComplianceScreeningRequest;
import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.infrastructure.config.ComplianceTypedContractConfiguration;
import com.bank.compliance.infrastructure.web.ComplianceController;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ComplianceTypedContractTest {

    @Test
    void shouldAcceptValidTypedContractAndRejectUnknownFieldsOrNullPrimitives() throws Exception {
        ComplianceScreeningService service = mock(ComplianceScreeningService.class);
        when(service.screen(any(ComplianceScreeningCommand.class)))
                .thenReturn(ComplianceResult.create("TX-TYPED-1", "C1", ComplianceDecision.PASS, List.of("COMPLIANT")));

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ComplianceController(service))
                .setMessageConverters(ComplianceTypedContractConfiguration.strictJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-TYPED-1","customerId":"C1","amount":150,"sanctionsHit":false,"kycVerified":true,"pep":false}
                        """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-TYPED-2","customerId":"C1","amount":150,"sanctionsHit":false,"kycVerified":true,"pep":false,"unexpectedField":"drift"}
                        """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-TYPED-3","customerId":"C1","amount":150,"sanctionsHit":null,"kycVerified":true,"pep":false}
                        """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/compliance/screen")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"transactionId":"TX-DUP-1","transactionId":"TX-DUP-2","customerId":"C1","amount":150,"sanctionsHit":false,"kycVerified":true,"pep":false}
                        """))
                .andExpect(status().isBadRequest());

        var parsed = ComplianceTypedContractConfiguration.strictContractObjectMapper()
                .readValue("""
                        {"transactionId":"TX-TYPED-4","customerId":"C1","amount":200,"sanctionsHit":false,"kycVerified":true,"pep":false}
                        """, ComplianceScreeningRequest.class);
        assertThat(parsed.transactionId()).isEqualTo("TX-TYPED-4");
        verify(service).screen(any(ComplianceScreeningCommand.class));
        verifyNoMoreInteractions(service);
    }
}
