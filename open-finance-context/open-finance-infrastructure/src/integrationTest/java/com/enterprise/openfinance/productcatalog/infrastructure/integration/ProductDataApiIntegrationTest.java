package com.enterprise.openfinance.productcatalog.infrastructure.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("integration")
@SpringBootTest(
        classes = ProductDataApiIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = "spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration"
)
@AutoConfigureMockMvc(addFilters = false)
class ProductDataApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldFilterProductsAndReturnCacheHitAndNotModified() throws Exception {
        MvcResult first = mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-1")
                        .param("type", "PCA")
                        .accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-OF-Cache", "MISS"))
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.Data.Product").isArray())
                .andExpect(jsonPath("$.Data.Product[*].Type", everyItem(is("PCA"))))
                .andReturn();

        String etag = first.getResponse().getHeader("ETag");

        mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-1")
                        .param("type", "PCA")
                        .accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-OF-Cache", "HIT"));

        mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-1")
                        .param("type", "PCA")
                        .header("If-None-Match", etag)
                        .accept("application/json"))
                .andExpect(status().isNotModified());
    }

    @Test
    void shouldSupportSmeFilterAndRejectInvalidRequests() throws Exception {
        mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-2")
                        .param("segment", "SME")
                        .accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Data.Product[*].Segment", everyItem(is("SME"))));

        mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-3")
                        .header("Authorization", "Basic invalid")
                        .accept("application/json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(get("/open-finance/v1/products")
                        .header("X-FAPI-Interaction-ID", "ix-product-catalog-int-4")
                        .param("type", "PCA' OR '1'='1")
                        .accept("application/json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            SecurityAutoConfiguration.class,
            OAuth2ResourceServerAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.productcatalog.application",
            "com.enterprise.openfinance.productcatalog.infrastructure"
    })
    static class TestApplication {
    }
}
