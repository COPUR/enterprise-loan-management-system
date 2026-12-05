package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = false)
public record FreezeWalletRequest(
    @NotBlank @Size(max = 256) String reason
) {
}
