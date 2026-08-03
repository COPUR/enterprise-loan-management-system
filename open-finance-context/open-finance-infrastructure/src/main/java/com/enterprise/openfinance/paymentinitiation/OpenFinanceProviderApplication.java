package com.enterprise.openfinance.paymentinitiation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.enterprise.openfinance.paymentinitiation")
public class OpenFinanceProviderApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpenFinanceProviderApplication.class, args);
    }
}
