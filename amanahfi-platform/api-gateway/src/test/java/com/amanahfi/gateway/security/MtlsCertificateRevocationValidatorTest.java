package com.amanahfi.gateway.security;

import com.sun.net.httpserver.HttpServer;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AccessDescription;
import org.bouncycastle.asn1.x509.AuthorityInformationAccess;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.CRLDistPoint;
import org.bouncycastle.asn1.x509.CRLReason;
import org.bouncycastle.asn1.x509.DistributionPoint;
import org.bouncycastle.asn1.x509.DistributionPointName;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CRLHolder;
import org.bouncycastle.cert.X509v2CRLBuilder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CRLConverter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.ocsp.BasicOCSPResp;
import org.bouncycastle.cert.ocsp.BasicOCSPRespBuilder;
import org.bouncycastle.cert.ocsp.CertificateID;
import org.bouncycastle.cert.ocsp.CertificateStatus;
import org.bouncycastle.cert.ocsp.OCSPReq;
import org.bouncycastle.cert.ocsp.OCSPResp;
import org.bouncycastle.cert.ocsp.OCSPRespBuilder;
import org.bouncycastle.cert.ocsp.Req;
import org.bouncycastle.cert.ocsp.RevokedStatus;
import org.bouncycastle.cert.ocsp.UnknownStatus;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.SslInfo;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class MtlsCertificateRevocationValidatorTest {

    @TempDir
    Path tempDir;

    private HttpServer server;

    @BeforeAll
    static void registerBc() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldLoadTrustedRootCaFromPemVerifyCrlAndAcceptOrRejectRevokedCerts() throws Exception {
        KeyPair caKeys = generateRsa2048();
        X509Certificate rootCa = createCaCert("CN=AmanahFi Root CA", caKeys);
        Path caPem = writePem(tempDir.resolve("trusted-ca.pem"), rootCa);

        AtomicReference<byte[]> crlBytesRef = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ca.crl", exchange -> {
            byte[] body = crlBytesRef.get();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String crlUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/ca.crl";

        KeyPair clientKeys = generateRsa2048();
        X509Certificate activeCert = createClientCert(
                "CN=CBDC Participant 1", BigInteger.valueOf(1001), clientKeys, rootCa, caKeys, crlUrl, null, false);
        X509Certificate revokedCert = createClientCert(
                "CN=Revoked Participant", BigInteger.valueOf(2002), clientKeys, rootCa, caKeys, crlUrl, null, false);

        X509CRL crl = buildCrl(rootCa, caKeys, BigInteger.valueOf(2002));
        crlBytesRef.set(crl.getEncoded());

        MtlsCertificateRevocationValidator validator = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(
                        caPem.toString(), true, false, true, Duration.ofSeconds(2)));

        assertThat(validator.getTrustedRoots()).hasSize(1);
        assertThat(validator.validateChain(List.of(activeCert, rootCa)).valid()).isTrue();

        var revokedResult = validator.validateChain(List.of(revokedCert, rootCa));
        assertThat(revokedResult.valid()).isFalse();
        assertThat(revokedResult.errorCode()).isEqualTo("CERT_REVOKED");
        assertThat(revokedResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.REVOKED);

        // Tampered / untrusted CRL signature falls back to UNAVAILABLE under fail-closed policy
        KeyPair attackerKeys = generateRsa2048();
        X509Certificate attackerCa = createCaCert("CN=Attacker CA", attackerKeys);
        X509CRL untrustedCrl = buildCrl(attackerCa, attackerKeys, BigInteger.ZERO);
        crlBytesRef.set(untrustedCrl.getEncoded());
        var untrustedCrlResult = validator.validateChain(List.of(activeCert, rootCa));
        assertThat(untrustedCrlResult.valid()).isFalse();
        assertThat(untrustedCrlResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);

        // Policy with null timeout normalizes to 2s and disabled checks skip network calls
        MtlsCertificateRevocationValidator disabledChecks = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(caPem.toString(), false, false, true, null));
        assertThat(disabledChecks.validateChain(List.of(activeCert, rootCa)).valid()).isTrue();
    }

    @Test
    void shouldVerifyOcspResponderAndEnforceFailClosedVsSoftFailPolicyWhenUnavailable() throws Exception {
        KeyPair caKeys = generateRsa2048();
        X509Certificate rootCa = createCaCert("CN=AmanahFi OCSP CA", caKeys);
        Path caPem = writePem(tempDir.resolve("ocsp-ca.pem"), rootCa);

        AtomicBoolean ocspHealthy = new AtomicBoolean(true);
        AtomicReference<Date> nextUpdateOverride = new AtomicReference<>(null);
        AtomicReference<X509Certificate> delegatedCertRef = new AtomicReference<>(null);
        AtomicReference<KeyPair> delegatedKeysRef = new AtomicReference<>(null);
        BigInteger revokedSerial = BigInteger.valueOf(3003);
        BigInteger unknownSerial = BigInteger.valueOf(3004);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ocsp", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            if (!ocspHealthy.get()) {
                exchange.sendResponseHeaders(503, 0);
                exchange.close();
                return;
            }
            try {
                byte[] respBytes = buildOcspResponse(
                        reqBytes,
                        delegatedCertRef.get() != null ? delegatedCertRef.get() : rootCa,
                        delegatedKeysRef.get() != null ? delegatedKeysRef.get() : caKeys,
                        delegatedCertRef.get(),
                        revokedSerial,
                        unknownSerial,
                        nextUpdateOverride.get());
                exchange.getResponseHeaders().add("Content-Type", "application/ocsp-response");
                exchange.sendResponseHeaders(200, respBytes.length);
                exchange.getResponseBody().write(respBytes);
                exchange.close();
            } catch (Exception ex) {
                exchange.sendResponseHeaders(500, 0);
                exchange.close();
            }
        });
        server.start();
        String ocspUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/ocsp";

        KeyPair clientKeys = generateRsa2048();
        X509Certificate goodCert = createClientCert(
                "CN=CBDC Good", BigInteger.valueOf(3001), clientKeys, rootCa, caKeys, null, ocspUrl, false);
        X509Certificate revokedCert = createClientCert(
                "CN=CBDC Revoked", revokedSerial, clientKeys, rootCa, caKeys, null, ocspUrl, false);
        X509Certificate unknownCert = createClientCert(
                "CN=CBDC Unknown", unknownSerial, clientKeys, rootCa, caKeys, null, ocspUrl, false);

        MtlsCertificateRevocationValidator failClosed = new MtlsCertificateRevocationValidator(
                MtlsCertificateRevocationValidator.RevocationPolicy.failClosed(caPem.toString()));
        MtlsCertificateRevocationValidator softFail = new MtlsCertificateRevocationValidator(
                MtlsCertificateRevocationValidator.RevocationPolicy.softFail(caPem.toString()));

        var goodResult = failClosed.validateChain(List.of(goodCert));
        assertThat(goodResult.valid()).isTrue();
        assertThat(goodResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.VALID);
        assertThat(goodResult.softFailUsed()).isFalse();

        var revokedResult = failClosed.validateChain(List.of(revokedCert));
        assertThat(revokedResult.valid()).isFalse();
        assertThat(revokedResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.REVOKED);

        var unknownResult = failClosed.validateChain(List.of(unknownCert));
        assertThat(unknownResult.valid()).isFalse();
        assertThat(unknownResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);

        // Stale OCSP nextUpdate must be rejected fail-closed
        nextUpdateOverride.set(Date.from(Instant.now().minusSeconds(60)));
        var staleOcspResult = failClosed.validateChain(List.of(goodCert));
        assertThat(staleOcspResult.valid()).isFalse();
        assertThat(staleOcspResult.errorMessage()).contains("stale OCSP");
        nextUpdateOverride.set(null);

        // Delegated OCSP responder: accepted only when embedding valid cert with id-kp-OCSPSigning EKU
        KeyPair responderKeys = generateRsa2048();
        X509Certificate validResponder = createOcspResponderCert("CN=Delegated OCSP", responderKeys, rootCa, caKeys, true);
        delegatedCertRef.set(validResponder);
        delegatedKeysRef.set(responderKeys);
        assertThat(failClosed.validateChain(List.of(goodCert)).valid()).isTrue();

        X509Certificate responderWithoutEku = createOcspResponderCert("CN=No-EKU OCSP", responderKeys, rootCa, caKeys, false);
        delegatedCertRef.set(responderWithoutEku);
        assertThat(failClosed.validateChain(List.of(goodCert)).valid()).isFalse();
        delegatedCertRef.set(null);
        delegatedKeysRef.set(null);

        // Simulate responder outage
        ocspHealthy.set(false);
        var hardFailResult = failClosed.validateChain(List.of(goodCert));
        assertThat(hardFailResult.valid()).isFalse();
        assertThat(hardFailResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);
        assertThat(hardFailResult.errorMessage()).contains("fail-closed");

        var softFailResult = softFail.validateChain(List.of(goodCert));
        assertThat(softFailResult.valid()).isTrue();
        assertThat(softFailResult.softFailUsed()).isTrue();
        assertThat(softFailResult.revocationStatus()).isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);
    }

    @Test
    void shouldRejectUntrustedExpiredAndRevokedClientCertsInReactiveGatewayFilterAndConfig() throws Exception {
        KeyPair caKeys = generateRsa2048();
        KeyPair rogueCaKeys = generateRsa2048();
        X509Certificate rootCa = createCaCert("CN=AmanahFi Filter CA", caKeys);
        X509Certificate rogueCa = createCaCert("CN=Rogue CA", rogueCaKeys);
        Path caPem = writePem(tempDir.resolve("filter-ca.pem"), rootCa);

        X509CRL crl = buildCrl(rootCa, caKeys, BigInteger.valueOf(4002));
        AtomicReference<byte[]> filterCrlRef = new AtomicReference<>(crl.getEncoded());
        AtomicInteger ssrfHits = new AtomicInteger(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/filter.crl", exchange -> {
            byte[] body = filterCrlRef.get();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ssrf-trap.crl", exchange -> {
            ssrfHits.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        server.start();
        String crlHttpUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/filter.crl";
        String ssrfTrapUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/ssrf-trap.crl";

        KeyPair clientKeys = generateRsa2048();
        X509Certificate validCert = createClientCert(
                "CN=Gateway Client", BigInteger.valueOf(4001), clientKeys, rootCa, caKeys, crlHttpUrl, null, false);
        X509Certificate revokedCert = createClientCert(
                "CN=Revoked Client", BigInteger.valueOf(4002), clientKeys, rootCa, caKeys, crlHttpUrl, null, false);
        X509Certificate expiredCert = createClientCert(
                "CN=Expired Client", BigInteger.valueOf(4003), clientKeys, rootCa, caKeys, crlHttpUrl, null, true);
        X509Certificate rogueCert = createClientCert(
                "CN=Rogue Client", BigInteger.valueOf(4004), clientKeys, rogueCa, rogueCaKeys, ssrfTrapUrl, null, false);

        MtlsCertificateRevocationValidator validator = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(
                        caPem.toString(), true, false, true, Duration.ofSeconds(2)));
        MtlsCertificateRevocationFilter optionalFilter = new MtlsCertificateRevocationFilter(validator, false);
        MtlsCertificateRevocationFilter strictFilter = new MtlsCertificateRevocationFilter(validator, true);

        // No peer cert allowed when optional, AND spoofed X-Client-Cert-* headers are stripped
        MockServerWebExchange noCertOptional = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer")
                        .header(MtlsCertificateRevocationFilter.CLIENT_FINGERPRINT_HEADER, "spoofed-fp")
                        .header(MtlsCertificateRevocationFilter.CLIENT_SUBJECT_HEADER, "CN=Spoofed")
                        .header("X-Client-Cert-Custom", "spoofed-custom")
                        .build());
        AtomicBoolean reachedChain = new AtomicBoolean(false);
        optionalFilter.filter(noCertOptional, ex -> {
            reachedChain.set(true);
            assertThat(ex.getRequest().getHeaders().containsHeader(MtlsCertificateRevocationFilter.CLIENT_FINGERPRINT_HEADER)).isFalse();
            assertThat(ex.getRequest().getHeaders().containsHeader(MtlsCertificateRevocationFilter.CLIENT_SUBJECT_HEADER)).isFalse();
            assertThat(ex.getRequest().getHeaders().containsHeader("X-Client-Cert-Custom")).isFalse();
            return Mono.empty();
        }).block();
        assertThat(reachedChain.get()).isTrue();

        // Missing peer cert rejected when requireClientCertificate=true
        MockServerWebExchange noCertStrict = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer").build());
        strictFilter.filter(noCertStrict, ex -> Mono.empty()).block();
        assertThat(noCertStrict.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Valid mTLS client cert overwrites any incoming spoofed X-Client-Cert-* headers
        MockServerWebExchange validEx = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer")
                        .header(MtlsCertificateRevocationFilter.CLIENT_FINGERPRINT_HEADER, "spoofed-fp")
                        .header(MtlsCertificateRevocationFilter.CLIENT_SUBJECT_HEADER, "CN=Spoofed")
                        .header("X-Client-Cert-Custom", "spoofed-custom")
                        .sslInfo(sslInfo(validCert, rootCa))
                        .build());
        AtomicReference<String> seenFingerprint = new AtomicReference<>();
        AtomicReference<String> seenSubject = new AtomicReference<>();
        strictFilter.filter(validEx, ex -> {
            seenFingerprint.set(ex.getRequest().getHeaders().getFirst(MtlsCertificateRevocationFilter.CLIENT_FINGERPRINT_HEADER));
            seenSubject.set(ex.getRequest().getHeaders().getFirst(MtlsCertificateRevocationFilter.CLIENT_SUBJECT_HEADER));
            assertThat(ex.getRequest().getHeaders().containsHeader("X-Client-Cert-Custom")).isFalse();
            return Mono.empty();
        }).block();
        assertThat(seenFingerprint.get()).isNotBlank().hasSize(64).isNotEqualTo("spoofed-fp");
        assertThat(seenSubject.get()).isEqualTo("CN=Gateway Client");

        // Revoked, expired, and rogue-CA certificates are all rejected 401
        for (X509Certificate badCert : List.of(revokedCert, expiredCert, rogueCert)) {
            MockServerWebExchange badEx = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/v1/payments/transfer")
                            .sslInfo(sslInfo(badCert))
                            .build());
            strictFilter.filter(badEx, ex -> Mono.empty()).block();
            assertThat(badEx.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(badEx.getResponse().getBodyAsString().block()).contains("revocation_status");
        }

        // Empty chain rejection
        assertThat(validator.validateChain(List.of()).errorCode()).isEqualTo("EMPTY_CHAIN");
        validator.reloadTrustedRoots();
        assertThat(validator.getTrustedRoots()).hasSize(1);

        // Fapi2SecurityConfig integration wiring from environment properties
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.profiles.active", "test")
                .withProperty("amanahfi.security.mtls.trusted-ca-path", caPem.toString())
                .withProperty("amanahfi.security.mtls.crl-check-enabled", "true")
                .withProperty("amanahfi.security.mtls.ocsp-check-enabled", "false")
                .withProperty("amanahfi.security.mtls.fail-closed", "true")
                .withProperty("amanahfi.security.mtls.require-client-cert", "false");
        env.setActiveProfiles("test");
        Fapi2SecurityConfig securityConfig = new Fapi2SecurityConfig();
        ReflectionTestUtils.setField(securityConfig, "allowedOriginPatterns", "https://*.example.com");
        assertThat(securityConfig.mtlsCertificateRevocationValidator(env).getTrustedRoots()).hasSize(1);
        SecurityWebFilterChain securityChain = securityConfig.securityWebFilterChain(
                ServerHttpSecurity.http(), new DPoPTokenValidator(), env);
        assertThat(securityChain.getWebFilters().collectList().block())
                .anySatisfy(f -> assertThat(f).isInstanceOf(MtlsCertificateRevocationFilter.class));

        // Reactive WebTestClient functional pipeline verification (strict mTLS filter rejects unauthenticated HTTP)
        WebTestClient strictClient = WebTestClient.bindToWebHandler(ex -> ex.getResponse().setComplete())
                .webFilter(strictFilter)
                .build();
        strictClient.get().uri("/api/v1/payments/transfer")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("WWW-Authenticate", "Mutual-TLS")
                .expectBody(String.class).value(body -> assertThat(body).contains("CLIENT_CERT_REQUIRED"));

        // Optional mTLS filter forwards request safely through reactive WebTestClient pipeline
        WebTestClient optionalClient = WebTestClient.bindToWebHandler(ex -> ex.getResponse().setComplete())
                .webFilter(optionalFilter)
                .build();
        optionalClient.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();

        // Empty / invalid PEM path & single-arg filter constructor
        assertThat(new MtlsCertificateRevocationValidator(
                MtlsCertificateRevocationValidator.RevocationPolicy.failClosed("")).getTrustedRoots()).isEmpty();
        assertThat(new MtlsCertificateRevocationValidator(
                MtlsCertificateRevocationValidator.RevocationPolicy.failClosed(tempDir.resolve("missing.pem").toString())).getTrustedRoots())
                .isEmpty();
        Path badPem = Files.writeString(tempDir.resolve("corrupt.pem"), "not-a-valid-pem", StandardCharsets.UTF_8);
        assertThat(new MtlsCertificateRevocationValidator(
                MtlsCertificateRevocationValidator.RevocationPolicy.failClosed(badPem.toString())).getTrustedRoots())
                .isEmpty();
        assertThat(new MtlsCertificateRevocationFilter(validator)).isNotNull();

        // Stale CRL nextUpdate rejected under fail-closed policy
        Instant past = Instant.now().minusSeconds(60);
        org.bouncycastle.cert.X509v2CRLBuilder staleCrlBuilder = new org.bouncycastle.cert.X509v2CRLBuilder(
                new X500Name(rootCa.getSubjectX500Principal().getName()), Date.from(past.minusSeconds(3600)));
        staleCrlBuilder.setNextUpdate(Date.from(past));
        X509CRL staleCrl = new JcaX509CRLConverter().setProvider("BC")
                .getCRL(staleCrlBuilder.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));
        filterCrlRef.set(staleCrl.getEncoded());
        var staleResult = validator.validateChain(List.of(validCert, rootCa));
        assertThat(staleResult.valid()).isFalse();
        assertThat(staleResult.errorMessage()).contains("stale CRL");

        // Pre-trust SSRF guard: rogueCert's /ssrf-trap.crl endpoint was NEVER contacted
        assertThat(ssrfHits.get()).isZero();

        // Non-CA intermediate leaf cert is rejected before revocation lookup
        assertThat(validator.validateChain(List.of(validCert, validCert, rootCa)).valid()).isFalse();

        // Certificate without CDP/OCSP fails closed when both checks are enabled
        X509Certificate noRevocationExtCert = createClientCert(
                "CN=No CDP Client", BigInteger.valueOf(4005), clientKeys, rootCa, caKeys, null, null, false);
        assertThat(validator.validateChain(List.of(noRevocationExtCert, rootCa)).valid()).isFalse();

        // file:// scheme CDP URI is disallowed and rejected fail-closed
        String disallowedFileUri = tempDir.resolve("ignored.crl").toUri().toString();
        X509Certificate fileSchemeCert = createClientCert(
                "CN=File URI Client", BigInteger.valueOf(4006), clientKeys, rootCa, caKeys, disallowedFileUri, null, false);
        assertThat(validator.validateChain(List.of(fileSchemeCert, rootCa)).valid()).isFalse();

        // Mismatched chain issuer rejected
        assertThat(validator.validateChain(List.of(validCert, rogueCa, rootCa)).valid()).isFalse();
    }

    @Test
    void shouldCheckRevocationForNonRootIntermediatesEnforceFreshnessWindowAndPathLenConstraint() throws Exception {
        KeyPair rootKeys = generateRsa2048();
        KeyPair interKeys = generateRsa2048();
        KeyPair subInterKeys = generateRsa2048();
        KeyPair leafKeys = generateRsa2048();

        X509Certificate rootCa = createCaCert("CN=AmanahFi Top Root CA", rootKeys);
        Path rootPem = writePem(tempDir.resolve("top-root.pem"), rootCa);

        AtomicReference<byte[]> rootCrlBytes = new AtomicReference<>();
        AtomicReference<byte[]> interCrlBytes = new AtomicReference<>();
        AtomicReference<Date> ocspThisUpdate = new AtomicReference<>(new Date());
        AtomicReference<Date> ocspNextUpdate = new AtomicReference<>(Date.from(Instant.now().plusSeconds(3600)));

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/root.crl", ex -> {
            byte[] b = rootCrlBytes.get();
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/inter.crl", ex -> {
            byte[] b = interCrlBytes.get();
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/ocsp", ex -> {
            byte[] reqBytes = ex.getRequestBody().readAllBytes();
            try {
                OCSPReq req = new OCSPReq(reqBytes);
                BasicOCSPRespBuilder respBuilder = new BasicOCSPRespBuilder(
                        new org.bouncycastle.cert.ocsp.RespID(new X500Name(rootCa.getSubjectX500Principal().getName())));
                for (Req singleReq : req.getRequestList()) {
                    respBuilder.addResponse(singleReq.getCertID(), CertificateStatus.GOOD,
                            ocspThisUpdate.get(), ocspNextUpdate.get(), null);
                }
                ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(rootKeys.getPrivate());
                OCSPResp fullResp = new OCSPRespBuilder().build(
                        OCSPRespBuilder.SUCCESSFUL, respBuilder.build(signer, null, new Date()));
                byte[] b = fullResp.getEncoded();
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            } catch (Exception e) {
                ex.sendResponseHeaders(500, 0);
                ex.close();
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        X509Certificate intermediateCa = createIntermediateCaCert(
                "CN=AmanahFi Intermediate CA", BigInteger.valueOf(5001), interKeys, rootCa, rootKeys,
                baseUrl + "/root.crl", null, null);
        X509Certificate leafCert = createClientCert(
                "CN=Leaf Under Intermediate", BigInteger.valueOf(5002), leafKeys, intermediateCa, interKeys,
                baseUrl + "/inter.crl", null, false);

        rootCrlBytes.set(buildCrlWithTimes(rootCa, rootKeys, BigInteger.valueOf(9999),
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));
        interCrlBytes.set(buildCrlWithTimes(intermediateCa, interKeys, BigInteger.valueOf(9999),
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));

        MtlsCertificateRevocationValidator validator = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(
                        rootPem.toString(), true, true, true, Duration.ofSeconds(2)));

        // 1. Valid multi-tier chain [leaf, intermediate, root] passes when both leaf & intermediate are GOOD
        assertThat(validator.validateChain(List.of(leafCert, intermediateCa, rootCa)).valid()).isTrue();

        // 2. Revoking the intermediate CA MUST reject the chain even while the leaf CRL reports GOOD
        rootCrlBytes.set(buildCrlWithTimes(rootCa, rootKeys, BigInteger.valueOf(5001),
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));
        var revokedIntermediateResult = validator.validateChain(List.of(leafCert, intermediateCa, rootCa));
        assertThat(revokedIntermediateResult.valid()).isFalse();
        assertThat(revokedIntermediateResult.errorCode()).isEqualTo("CERT_REVOKED");
        assertThat(revokedIntermediateResult.revocationStatus())
                .isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.REVOKED);

        // Restore unrevoked root CRL
        rootCrlBytes.set(buildCrlWithTimes(rootCa, rootKeys, BigInteger.valueOf(9999),
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));

        // 3. Stale CRL thisUpdate (>24h old) with future nextUpdate MUST be rejected
        interCrlBytes.set(buildCrlWithTimes(intermediateCa, interKeys, BigInteger.valueOf(9999),
                Instant.now().minus(Duration.ofHours(25)), Instant.now().plusSeconds(3600)));
        var staleCrlThisUpdateResult = validator.validateChain(List.of(leafCert, intermediateCa, rootCa));
        assertThat(staleCrlThisUpdateResult.valid()).isFalse();
        assertThat(staleCrlThisUpdateResult.revocationStatus())
                .isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);

        // 4. Stale OCSP thisUpdate (>24h old) with future nextUpdate MUST be rejected
        X509Certificate ocspLeaf = createClientCert(
                "CN=OCSP Freshness Leaf", BigInteger.valueOf(5003), leafKeys, rootCa, rootKeys,
                null, baseUrl + "/ocsp", false);
        ocspThisUpdate.set(Date.from(Instant.now().minus(Duration.ofHours(25))));
        var staleOcspThisUpdateResult = validator.validateChain(List.of(ocspLeaf, rootCa));
        assertThat(staleOcspThisUpdateResult.valid()).isFalse();
        assertThat(staleOcspThisUpdateResult.revocationStatus())
                .isEqualTo(MtlsCertificateRevocationValidator.RevocationStatus.UNAVAILABLE);
        ocspThisUpdate.set(new Date());

        // 5. CA pathLenConstraint enforcement: root with pathLen=0 cannot authorize sub-intermediate CA below it
        X509Certificate constrainedRoot = createIntermediateCaCert(
                "CN=Constrained Root CA", BigInteger.valueOf(6000), rootKeys, rootCa, rootKeys,
                null, null, 0);
        // Self-signed constrained root saved to PEM
        X509Certificate selfSignedConstrainedRoot = createCaCertWithPathLen("CN=Constrained Root CA", rootKeys, 0);
        Path constrainedPem = writePem(tempDir.resolve("constrained-root.pem"), selfSignedConstrainedRoot);
        MtlsCertificateRevocationValidator pathLenValidator = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(
                        constrainedPem.toString(), false, false, true, Duration.ofSeconds(2)));
        X509Certificate level1SubCa = createIntermediateCaCert(
                "CN=Level1 SubCA", BigInteger.valueOf(6001), subInterKeys, selfSignedConstrainedRoot, rootKeys,
                null, null, null);
        X509Certificate leafUnderSubCa = createClientCert(
                "CN=Leaf Under SubCA", BigInteger.valueOf(6002), leafKeys, level1SubCa, subInterKeys,
                null, null, false);
        var pathLenViolation = pathLenValidator.validateChain(List.of(leafUnderSubCa, level1SubCa, selfSignedConstrainedRoot));
        assertThat(pathLenViolation.valid()).isFalse();
        assertThat(pathLenViolation.errorMessage()).contains("pathLenConstraint");
        assertThat(constrainedRoot).isNotNull();
    }

    private static SslInfo sslInfo(X509Certificate... certs) {
        return new SslInfo() {
            @Override
            public String getSessionId() {
                return "tls-session-1";
            }

            @Override
            public X509Certificate[] getPeerCertificates() {
                return certs;
            }
        };
    }

    private static KeyPair generateRsa2048() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    private static X509Certificate createCaCert(String dn, KeyPair keys) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                new X500Name(dn),
                BigInteger.ONE,
                Date.from(now.minusSeconds(3600)),
                Date.from(now.plusSeconds(86400)),
                new X500Name(dn),
                keys.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static X509Certificate createCaCertWithPathLen(String dn, KeyPair keys, int pathLenConstraint) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                new X500Name(dn),
                BigInteger.ONE,
                Date.from(now.minusSeconds(3600)),
                Date.from(now.plusSeconds(86400)),
                new X500Name(dn),
                keys.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(pathLenConstraint));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static X509Certificate createIntermediateCaCert(
            String dn,
            BigInteger serial,
            KeyPair keys,
            X509Certificate issuerCert,
            KeyPair issuerKeys,
            String crlUri,
            String ocspUri,
            Integer pathLenConstraint) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                issuerCert, serial, Date.from(now.minusSeconds(300)), Date.from(now.plusSeconds(86400)),
                new X500Name(dn), keys.getPublic());
        builder.addExtension(Extension.basicConstraints, true,
                pathLenConstraint != null ? new BasicConstraints(pathLenConstraint) : new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        if (crlUri != null) {
            DistributionPoint dp = new DistributionPoint(
                    new DistributionPointName(new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, crlUri))),
                    null, null);
            builder.addExtension(Extension.cRLDistributionPoints, false, new CRLDistPoint(new DistributionPoint[]{dp}));
        }
        if (ocspUri != null) {
            AuthorityInformationAccess aia = new AuthorityInformationAccess(
                    new AccessDescription(new ASN1ObjectIdentifier(AccessDescription.id_ad_ocsp.getId()),
                            new GeneralName(GeneralName.uniformResourceIdentifier, ocspUri)));
            builder.addExtension(Extension.authorityInfoAccess, false, aia);
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(issuerKeys.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static byte[] buildCrlWithTimes(
            X509Certificate caCert,
            KeyPair caKeys,
            BigInteger revokedSerial,
            Instant thisUpdate,
            Instant nextUpdate) throws Exception {
        X509v2CRLBuilder crlBuilder = new X509v2CRLBuilder(
                new X500Name(caCert.getSubjectX500Principal().getName()),
                Date.from(thisUpdate));
        if (nextUpdate != null) {
            crlBuilder.setNextUpdate(Date.from(nextUpdate));
        }
        crlBuilder.addCRLEntry(revokedSerial, Date.from(thisUpdate.plusSeconds(1)), CRLReason.keyCompromise);
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate());
        X509CRLHolder holder = crlBuilder.build(signer);
        return new JcaX509CRLConverter().setProvider("BC").getCRL(holder).getEncoded();
    }

    private static X509Certificate createClientCert(
            String dn,
            BigInteger serial,
            KeyPair keys,
            X509Certificate caCert,
            KeyPair caKeys,
            String crlUri,
            String ocspUri,
            boolean expired) throws Exception {
        Instant now = Instant.now();
        Date notBefore = expired ? Date.from(now.minusSeconds(7200)) : Date.from(now.minusSeconds(300));
        Date notAfter = expired ? Date.from(now.minusSeconds(60)) : Date.from(now.plusSeconds(3600));

        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                caCert, serial, notBefore, notAfter, new X500Name(dn), keys.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        if (crlUri != null) {
            DistributionPoint dp = new DistributionPoint(
                    new DistributionPointName(new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, crlUri))),
                    null, null);
            builder.addExtension(Extension.cRLDistributionPoints, false, new CRLDistPoint(new DistributionPoint[]{dp}));
        }
        if (ocspUri != null) {
            AuthorityInformationAccess aia = new AuthorityInformationAccess(
                    new AccessDescription(new ASN1ObjectIdentifier(AccessDescription.id_ad_ocsp.getId()),
                            new GeneralName(GeneralName.uniformResourceIdentifier, ocspUri)));
            builder.addExtension(Extension.authorityInfoAccess, false, aia);
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static X509CRL buildCrl(X509Certificate caCert, KeyPair caKeys, BigInteger revokedSerial) throws Exception {
        Instant now = Instant.now();
        X509v2CRLBuilder crlBuilder = new X509v2CRLBuilder(
                new X500Name(caCert.getSubjectX500Principal().getName()),
                Date.from(now.minusSeconds(60)));
        crlBuilder.setNextUpdate(Date.from(now.plusSeconds(3600)));
        crlBuilder.addCRLEntry(revokedSerial, Date.from(now.minusSeconds(30)), CRLReason.keyCompromise);
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate());
        X509CRLHolder holder = crlBuilder.build(signer);
        return new JcaX509CRLConverter().setProvider("BC").getCRL(holder);
    }

    private static X509Certificate createOcspResponderCert(
            String dn,
            KeyPair responderKeys,
            X509Certificate caCert,
            KeyPair caKeys,
            boolean includeOcspSigningEku) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                caCert,
                BigInteger.valueOf(9001),
                Date.from(now.minusSeconds(300)),
                Date.from(now.plusSeconds(3600)),
                new X500Name(dn),
                responderKeys.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        if (includeOcspSigningEku) {
            builder.addExtension(Extension.extendedKeyUsage, false,
                    new ExtendedKeyUsage(KeyPurposeId.id_kp_OCSPSigning));
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate());
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));
    }

    private static byte[] buildOcspResponse(
            byte[] reqBytes,
            X509Certificate signerCert,
            KeyPair signerKeys,
            X509Certificate embeddedResponderCert,
            BigInteger revokedSerial,
            BigInteger unknownSerial,
            Date nextUpdate) throws Exception {
        OCSPReq req = new OCSPReq(reqBytes);
        BasicOCSPRespBuilder respBuilder = new BasicOCSPRespBuilder(
                new org.bouncycastle.cert.ocsp.RespID(new X500Name(signerCert.getSubjectX500Principal().getName())));
        for (Req singleReq : req.getRequestList()) {
            CertificateID cid = singleReq.getCertID();
            CertificateStatus status;
            if (cid.getSerialNumber().equals(revokedSerial)) {
                status = new RevokedStatus(new Date(), CRLReason.keyCompromise);
            } else if (cid.getSerialNumber().equals(unknownSerial)) {
                status = new UnknownStatus();
            } else {
                status = CertificateStatus.GOOD;
            }
            if (nextUpdate != null) {
                respBuilder.addResponse(cid, status, new Date(), nextUpdate, null);
            } else {
                respBuilder.addResponse(cid, status);
            }
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(signerKeys.getPrivate());
        JcaX509CertificateHolder[] chain = embeddedResponderCert == null
                ? null
                : new JcaX509CertificateHolder[]{new JcaX509CertificateHolder(embeddedResponderCert)};
        BasicOCSPResp basicResp = respBuilder.build(signer, chain, new Date());
        OCSPResp fullResp = new OCSPRespBuilder().build(OCSPRespBuilder.SUCCESSFUL, basicResp);
        return fullResp.getEncoded();
    }

    private static Path writePem(Path target, X509Certificate cert) throws Exception {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(cert.getEncoded());
        String pem = "-----BEGIN CERTIFICATE-----\n" + b64 + "\n-----END CERTIFICATE-----\n";
        Files.writeString(target, pem, StandardCharsets.UTF_8);
        return target;
    }
}
