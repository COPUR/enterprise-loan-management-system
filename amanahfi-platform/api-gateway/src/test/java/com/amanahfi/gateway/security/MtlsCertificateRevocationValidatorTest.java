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
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CRLHolder;
import org.bouncycastle.cert.X509v2CRLBuilder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CRLConverter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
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
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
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
import org.springframework.test.util.ReflectionTestUtils;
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
        BigInteger revokedSerial = BigInteger.valueOf(3003);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ocsp", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            if (!ocspHealthy.get()) {
                exchange.sendResponseHeaders(503, 0);
                exchange.close();
                return;
            }
            try {
                byte[] respBytes = buildOcspResponse(reqBytes, rootCa, caKeys, revokedSerial);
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
        Path crlFile = tempDir.resolve("revoked.crl");
        Files.write(crlFile, crl.getEncoded());
        String crlFileUri = crlFile.toUri().toString();

        KeyPair clientKeys = generateRsa2048();
        X509Certificate validCert = createClientCert(
                "CN=Gateway Client", BigInteger.valueOf(4001), clientKeys, rootCa, caKeys, crlFileUri, null, false);
        X509Certificate revokedCert = createClientCert(
                "CN=Revoked Client", BigInteger.valueOf(4002), clientKeys, rootCa, caKeys, crlFileUri, null, false);
        X509Certificate expiredCert = createClientCert(
                "CN=Expired Client", BigInteger.valueOf(4003), clientKeys, rootCa, caKeys, crlFileUri, null, true);
        X509Certificate rogueCert = createClientCert(
                "CN=Rogue Client", BigInteger.valueOf(4004), clientKeys, rogueCa, rogueCaKeys, crlFileUri, null, false);

        MtlsCertificateRevocationValidator validator = new MtlsCertificateRevocationValidator(
                new MtlsCertificateRevocationValidator.RevocationPolicy(
                        caPem.toString(), true, false, true, Duration.ofSeconds(2)));
        MtlsCertificateRevocationFilter optionalFilter = new MtlsCertificateRevocationFilter(validator, false);
        MtlsCertificateRevocationFilter strictFilter = new MtlsCertificateRevocationFilter(validator, true);

        // No peer cert allowed when optional
        MockServerWebExchange noCertOptional = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer").build());
        AtomicBoolean reachedChain = new AtomicBoolean(false);
        optionalFilter.filter(noCertOptional, ex -> {
            reachedChain.set(true);
            return Mono.empty();
        }).block();
        assertThat(reachedChain.get()).isTrue();

        // Missing peer cert rejected when requireClientCertificate=true
        MockServerWebExchange noCertStrict = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer").build());
        strictFilter.filter(noCertStrict, ex -> Mono.empty()).block();
        assertThat(noCertStrict.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Valid mTLS client cert passes and enriches fingerprint + subject headers
        MockServerWebExchange validEx = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/payments/transfer")
                        .sslInfo(sslInfo(validCert, rootCa))
                        .build());
        AtomicReference<String> seenFingerprint = new AtomicReference<>();
        strictFilter.filter(validEx, ex -> {
            seenFingerprint.set(ex.getRequest().getHeaders().getFirst(MtlsCertificateRevocationFilter.CLIENT_FINGERPRINT_HEADER));
            return Mono.empty();
        }).block();
        assertThat(seenFingerprint.get()).isNotBlank().hasSize(64);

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
        Files.write(crlFile, staleCrl.getEncoded());
        var staleResult = validator.validateChain(List.of(validCert, rootCa));
        assertThat(staleResult.valid()).isFalse();
        assertThat(staleResult.errorMessage()).contains("stale CRL");

        // Certificate without CDP/OCSP fails closed when both checks are enabled
        X509Certificate noRevocationExtCert = createClientCert(
                "CN=No CDP Client", BigInteger.valueOf(4005), clientKeys, rootCa, caKeys, null, null, false);
        assertThat(validator.validateChain(List.of(noRevocationExtCert, rootCa)).valid()).isFalse();

        // Mismatched chain issuer rejected
        assertThat(validator.validateChain(List.of(validCert, rogueCa, rootCa)).valid()).isFalse();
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

    private static byte[] buildOcspResponse(
            byte[] reqBytes,
            X509Certificate caCert,
            KeyPair caKeys,
            BigInteger revokedSerial) throws Exception {
        OCSPReq req = new OCSPReq(reqBytes);
        BasicOCSPRespBuilder respBuilder = new BasicOCSPRespBuilder(
                new org.bouncycastle.cert.ocsp.RespID(new X500Name(caCert.getSubjectX500Principal().getName())));
        for (Req singleReq : req.getRequestList()) {
            CertificateID cid = singleReq.getCertID();
            CertificateStatus status = cid.getSerialNumber().equals(revokedSerial)
                    ? new RevokedStatus(new Date(), CRLReason.keyCompromise)
                    : CertificateStatus.GOOD;
            respBuilder.addResponse(cid, status);
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate());
        BasicOCSPResp basicResp = respBuilder.build(signer, null, new Date());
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
