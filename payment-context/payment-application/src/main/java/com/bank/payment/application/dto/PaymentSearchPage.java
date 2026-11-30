package com.bank.payment.application.dto;

import java.util.List;

public record PaymentSearchPage(List<PaymentResponse> content, long totalElements, int page, int size) {
    public PaymentSearchPage {
        content = List.copyOf(content);
    }
}
