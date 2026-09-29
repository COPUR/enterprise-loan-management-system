package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.logging.LogFile;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The provider profile logs to stdout only (HLD § 21.5: container logs are shipped); a file log
 * is a local opt-in whose worst case must fit the pod's bounded /tmp emptyDir (DDD § 8 item 2).
 */
@Tag("unit")
class ProviderLoggingBudgetTest {

    // The provider /tmp emptyDir is sized 512Mi (XD-09); an opt-in file log must fit inside it.
    private static final DataSize EMPTY_DIR_BUDGET = DataSize.ofMegabytes(512);

    @Test
    void shouldResolveNoLogFileWithProfileDefaults() throws IOException {
        PropertyResolver defaults = providerProfileDefaults();

        assertThat(defaults.getProperty("logging.file.name")).isEmpty();
        assertThat(LogFile.get(defaults)).as("no file appender without OPF_LOG_FILE").isNull();
    }

    @Test
    void shouldKeepTheOptInFileLogWithinTheEmptyDirBudget() throws IOException {
        PropertyResolver defaults = providerProfileDefaults();

        DataSize maxFileSize = DataSize.parse(
                defaults.getRequiredProperty("logging.logback.rollingpolicy.max-file-size"));
        DataSize totalSizeCap = DataSize.parse(
                defaults.getRequiredProperty("logging.logback.rollingpolicy.total-size-cap"));

        assertThat(totalSizeCap.toBytes() + maxFileSize.toBytes())
                .as("archived history cap plus the active file")
                .isLessThanOrEqualTo(EMPTY_DIR_BUDGET.toBytes());
        assertThat(defaults.getRequiredProperty(
                "logging.logback.rollingpolicy.clean-history-on-start", Boolean.class)).isTrue();
    }

    /** Only the profile file, so unset OPF_LOG_* placeholders fall back to their defaults. */
    private static PropertyResolver providerProfileDefaults() throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("open-finance-provider", new ClassPathResource("application-open-finance-provider.yml"))
                .forEach(sources::addLast);
        return new PropertySourcesPropertyResolver(sources);
    }
}
