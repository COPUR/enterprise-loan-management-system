package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = false)
public record CbdcProblemResponse(
    String type,
    String title,
    int status,
    String detail,
    String instance,
    String code
) {
}
