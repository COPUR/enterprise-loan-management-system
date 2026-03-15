package com.enterprise.openfinance.personalfinancialdata;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "openfinance.personalfinancialdata.persistence.mode=inmemory",
        "openfinance.personalfinancialdata.cache.mode=inmemory"
})
@ActiveProfiles("test")
class ApplicationTest {
    @Test
    void contextLoads() {
    }
}
