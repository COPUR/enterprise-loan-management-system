package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.FileAppender;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots only Boot's logging with the provider profile and inspects the appenders it attaches, so
 * the stdout-only default is proven on the real configuration path, not only on property values.
 */
@Tag("unit")
class ProviderLoggingContextTest {

    @Test
    void shouldAttachNoFileAppenderByDefault() {
        List<Appender<ILoggingEvent>> appenders = rootAppendersWith(Map.of());

        assertThat(appenders).noneMatch(FileAppender.class::isInstance);
        assertThat(appenders).anyMatch(ConsoleAppender.class::isInstance);
    }

    @Test
    void shouldAttachNoFileAppenderWhenTheDeploymentClearsTheLogFile() {
        List<Appender<ILoggingEvent>> appenders = rootAppendersWith(Map.of("OPF_LOG_FILE", ""));

        assertThat(appenders).noneMatch(FileAppender.class::isInstance);
        assertThat(appenders).anyMatch(ConsoleAppender.class::isInstance);
    }

    @Test
    void shouldStillHonourALocalFileOptIn(@TempDir Path logs) {
        String logFile = logs.resolve("provider.json").toString();

        List<Appender<ILoggingEvent>> appenders = rootAppendersWith(Map.of("OPF_LOG_FILE", logFile));

        assertThat(appenders)
                .filteredOn(FileAppender.class::isInstance)
                .singleElement()
                .extracting(appender -> ((FileAppender<?>) appender).getFile())
                .isEqualTo(logFile);
    }

    private static List<Appender<ILoggingEvent>> rootAppendersWith(Map<String, Object> deploymentProperties) {
        // A cached test context may have initialized logging already; Boot then skips reconfiguring.
        LoggingSystem.get(ProviderLoggingContextTest.class.getClassLoader()).cleanUp();
        Logger root = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(Logger.ROOT_LOGGER_NAME);
        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(LoggingOnly.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .registerShutdownHook(false)
                .profiles("open-finance-provider")
                .properties(deploymentProperties)
                .run()) {
            root.iteratorForAppenders().forEachRemaining(appenders::add);
        } finally {
            detachFileAppenders(root);
        }
        return appenders;
    }

    // Closing the context marks logging uninitialized but leaves appenders attached to the JVM.
    private static void detachFileAppenders(Logger root) {
        List<Appender<ILoggingEvent>> files = new ArrayList<>();
        root.iteratorForAppenders().forEachRemaining(appender -> {
            if (appender instanceof FileAppender) {
                files.add(appender);
            }
        });
        files.forEach(appender -> {
            root.detachAppender(appender);
            appender.stop();
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class LoggingOnly {
    }
}
