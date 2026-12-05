package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = false)
public record CreateWalletRequest(
    @NotBlank @Size(max = 128) String walletId,
    @NotBlank @Size(max = 128) String ownerId,
    @NotBlank @Size(max = 128) String lfiId
) {
}
