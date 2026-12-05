package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = false)
public record TransferFundsRequest(
    @NotBlank @Size(max = 128) String fromWalletId,
    @NotBlank @Size(max = 128) String toWalletId,
    @NotBlank @Size(max = 32) String amount,
    @Size(max = 3) String currency
) {
}
