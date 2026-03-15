package com.enterprise.openfinance.businessfinancialdata;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "openfinance.businessfinancialdata.persistence.mode=inmemory",
        "openfinance.businessfinancialdata.cache.mode=inmemory",
        "openfinance.businessfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef"
})
@ActiveProfiles("test")
class ApplicationTest {
    @Test
    void contextLoads() {
    }
}
