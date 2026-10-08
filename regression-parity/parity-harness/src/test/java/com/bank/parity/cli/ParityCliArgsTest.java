package com.bank.parity.cli;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParityCliArgsTest {

    @Test
    void parsesTargetsTokenEndpointAndFilters() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {
                "--monolith-url", "http://monolith:8080",
                "--service-url", "svc-ln-loan-lifecycle=http://loan:8080",
                "--service-url", "svc-cus-profile-kyc=http://customer:8080",
                "--token-endpoint", "http://keycloak:8080/realms/fintechbankx/protocol/openid-connect/token",
                "--catalog", "regression-parity/catalog",
                "--out", "build/parity",
                "--context", "loan",
                "--currency", "AED",
                "--require-all"});

        assertThat(args.monolithUrl()).isEqualTo("http://monolith:8080");
        assertThat(args.serviceUrls()).containsEntry("svc-ln-loan-lifecycle", "http://loan:8080")
                .containsEntry("svc-cus-profile-kyc", "http://customer:8080");
        assertThat(args.tokenEndpoint()).endsWith("/token");
        assertThat(args.catalog()).isEqualTo(Path.of("regression-parity/catalog"));
        assertThat(args.out()).isEqualTo(Path.of("build/parity"));
        assertThat(args.context()).isEqualTo("loan");
        assertThat(args.currency()).isEqualTo("AED");
        assertThat(args.allowNotRunnable()).isFalse();
        assertThat(args.localIssuer()).isFalse();
        assertThat(args.cutover()).isFalse();
    }

    @Test
    void revisionsAreRecordedByName() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {"--monolith-url", "http://m",
                "--revision", "monolith=f5379e6", "--revision", "ln-loan-lifecycle=c9de96c"});

        assertThat(args.revisions()).containsEntry("monolith", "f5379e6").containsEntry("ln-loan-lifecycle", "c9de96c");
    }

    @Test
    void allowNotRunnableIsRefusedWithRequireAllOrCutover() {
        assertThat(ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--allow-not-runnable"})
                .allowNotRunnable()).isTrue();
        assertThat(ParityCliArgs.parse(new String[] {"--monolith-url", "http://m"}).allowNotRunnable()).isFalse();
        assertThatThrownBy(() -> ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--allow-not-runnable", "--cutover"}))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot be combined with --cutover");
        assertThatThrownBy(() -> ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--require-all", "--allow-not-runnable"}))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot be combined with --require-all");
    }

    @Test
    void defaultsCurrencyToUsdAndRequiresMonolithUrl() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--local-issuer"});

        assertThat(args.currency()).isEqualTo("USD");
        assertThat(args.localIssuer()).isTrue();
        assertThat(args.issuerKeyFile()).isNull();
        assertThatThrownBy(() -> ParityCliArgs.parse(new String[] {"--out", "x"}))
                .hasMessageContaining("--monolith-url");
    }

    @Test
    void serviceUrlsCanComeFromOneCommaSeparatedValue() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {"--monolith-url", "http://m",
                "--service-urls", "a=http://a:1,b=http://b:2"});

        assertThat(args.serviceUrls()).containsEntry("a", "http://a:1").containsEntry("b", "http://b:2");
    }

    @Test
    void localIssuerCanKeepItsKeyInAFile() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--local-issuer",
                "--issuer-port", "18180", "--issuer-key-file", "build/issuer-key.json"});

        assertThat(args.issuerPort()).isEqualTo(18180);
        assertThat(args.issuerKeyFile()).isEqualTo(Path.of("build/issuer-key.json"));
    }

    @Test
    void rejectsUnknownFlags() {
        assertThatThrownBy(() -> ParityCliArgs.parse(new String[] {"--monolith-url", "http://m", "--bogus"}))
                .hasMessageContaining("--bogus");
    }

    @Test
    void theOpenFinanceOracleHasItsOwnMonolithUrl() {
        ParityCliArgs args = ParityCliArgs.parse(new String[] {
                "--monolith-url", "http://monolith:8080", "--monolith-of-url", "http://monolith-of:8080"});

        assertThat(args.monolithOfUrl()).isEqualTo("http://monolith-of:8080");
        assertThat(args.monolithUrls()).containsEntry("monolith", "http://monolith:8080")
                .containsEntry("monolith-of", "http://monolith-of:8080");
        assertThat(ParityCliArgs.parse(new String[] {"--monolith-url", "http://m"}).monolithUrls())
                .containsOnlyKeys("monolith");
    }
}
