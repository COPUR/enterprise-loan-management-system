package com.enterprise.openfinance.consentauthorization.domain.port.out;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;

public interface ConsentEventPort {

    void publish(ConsentLifecycleEvent event);
}
