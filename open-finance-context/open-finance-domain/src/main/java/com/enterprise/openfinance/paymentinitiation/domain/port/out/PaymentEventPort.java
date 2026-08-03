package com.enterprise.openfinance.paymentinitiation.domain.port.out;

import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;

public interface PaymentEventPort {
    void publishSubmitted(PaymentSubmittedEvent event);
}
