package com.amanahfi.gateway.security;

import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.ASN1InputStream;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.x509.AccessDescription;
import org.bouncycastle.asn1.x509.AuthorityInformationAccess;
import org.bouncycastle.asn1.x509.CRLDistPoint;
import org.bouncycastle.asn1.x509.DistributionPoint;
import org.bouncycastle.asn1.x509.DistributionPointName;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.bouncycastle.cert.ocsp.BasicOCSPResp;
import org.bouncycastle.cert.ocsp.CertificateID;
import org.bouncycastle.cert.ocsp.CertificateStatus;
import org.bouncycastle.cert.ocsp.OCSPReq;
import org.bouncycastle.cert.ocsp.OCSPReqBuilder;
import org.bouncycastle.cert.ocsp.OCSPResp;
import org.bouncycastle.cert.ocsp.RevokedStatus;
import org.bouncycastle.cert.ocsp.SingleResp;
import org.bouncycastle.operator.ContentVerifierProvider;
import org.bouncycastle.operator.DigestCalculatorProvider;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates mTLS X.509 certificate chains against configured trusted root CAs,
 * Certificate Revocation Lists (CRLs), and Online Certificate Status Protocol (OCSP) responders,
 * honoring explicit fail-closed or soft-fail availability policy.
 */
@Slf4j
public class MtlsCertificateRevocationValidator {

    private static final Duration MAX_REVOCATION_AGE = Duration.ofHours(24);
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);
    private static final Pattern PEM_CERT_PATTERN = Pattern.compile(
            "-----BEGIN CERTIFICATE-----\\s*(.+?)\\s*-----END CERTIFICATE-----",
            Pattern.DOTALL);

    private final RevocationPolicy policy;
    private final HttpClient httpClient;
    private volatile List<X509Certificate> trustedRoots;

    public MtlsCertificateRevocationValidator(RevocationPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(policy.networkTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.trustedRoots = loadTrustedRootsFromConfiguredPath(policy.trustedCaPemPath());
    }

    public List<X509Certificate> getTrustedRoots() {
        return trustedRoots;
    }

    public void reloadTrustedRoots() {
        this.trustedRoots = loadTrustedRootsFromConfiguredPath(policy.trustedCaPemPath());
    }

    public ValidationResult validateChain(List<X509Certificate> chain) {
        if (chain == null || chain.isEmpty()) {
            return ValidationResult.rejected("EMPTY_CHAIN", "Certificate chain must not be empty",
                    RevocationStatus.UNKNOWN, List.of("Certificate chain is empty"));
        }

        List<String> errors = new ArrayList<>();
        Instant now = Instant.now();

        for (int i = 0; i < chain.size(); i++) {
            X509Certificate cert = chain.get(i);
            try {
                cert.checkValidity(Date.from(now));
            } catch (Exception ex) {
                errors.add("Certificate at index " + i + " outside validity window: " + ex.getMessage());
            }

            if (i > 0 && !isCaCertificate(cert)) {
                errors.add("Intermediate/root certificate at index " + i + " lacks CA basicConstraints/keyUsage");
            }
            if (i > 0 && cert.getBasicConstraints() >= 0 && cert.getBasicConstraints() < (i - 1)) {
                errors.add("CA pathLenConstraint violated at index " + i);
            }
            if (i < chain.size() - 1) {
                X509Certificate issuer = chain.get(i + 1);
                if (!verifySignature(cert, issuer)) {
                    errors.add("Certificate at index " + i + " is not signed by chain issuer " + (i + 1));
                }
            }
        }

        if (!isAnchoredInTrustedRoots(chain)) {
            errors.add("Certificate chain does not terminate at an eligible trusted root CA or violates pathLenConstraint");
        }

        // Prevent pre-trust SSRF: do not contact untrusted cert CDP/AIA URIs when chain/trust already failed
        if (!errors.isEmpty()) {
            return ValidationResult.rejected(
                    "CERT_VALIDATION_FAILED",
                    String.join("; ", errors),
                    RevocationStatus.UNKNOWN,
                    List.copyOf(errors));
        }

        X509Certificate leaf = chain.get(0);
        RevocationStatus aggregateStatus = RevocationStatus.VALID;
        String aggregateDetail = null;

        for (int i = 0; i < chain.size(); i++) {
            X509Certificate cert = chain.get(i);
            if (isDirectTrustedRoot(cert)) {
                continue;
            }
            Optional<X509Certificate> issuerOpt = resolveIssuerCertificate(cert, chain, i);
            RevocationCheckOutcome outcome = evaluateRevocation(cert, issuerOpt.orElse(null));
            if (outcome.status() == RevocationStatus.REVOKED) {
                aggregateStatus = RevocationStatus.REVOKED;
                errors.add("Certificate at index " + i + " serial " + cert.getSerialNumber()
                        + " is revoked (" + outcome.detail() + ")");
                break;
            }
            if (outcome.status() != RevocationStatus.VALID) {
                aggregateStatus = outcome.status();
                aggregateDetail = outcome.detail();
                if (policy.failClosedOnUnavailable()) {
                    errors.add("Revocation check unavailable at index " + i
                            + " under fail-closed policy (" + outcome.detail() + ")");
                    break;
                }
            }
        }

        boolean valid = errors.isEmpty();
        if (!valid) {
            return ValidationResult.rejected(
                    aggregateStatus == RevocationStatus.REVOKED ? "CERT_REVOKED" : "CERT_VALIDATION_FAILED",
                    String.join("; ", errors),
                    aggregateStatus,
                    List.copyOf(errors));
        }

        boolean softFailUsed = aggregateStatus != RevocationStatus.VALID;
        if (softFailUsed) {
            log.warn("Allowing certificate serial={} under soft-fail policy because revocation status was {}: {}",
                    leaf.getSerialNumber(), aggregateStatus, aggregateDetail);
        }

        return new ValidationResult(
                true,
                null,
                null,
                aggregateStatus,
                softFailUsed,
                sha256Fingerprint(leaf),
                leaf.getSubjectX500Principal().getName(),
                List.of());
    }

    RevocationCheckOutcome evaluateRevocation(X509Certificate leaf, X509Certificate issuer) {
        if (!policy.crlCheckEnabled() && !policy.ocspCheckEnabled()) {
            return new RevocationCheckOutcome(RevocationStatus.VALID, "Revocation checks disabled by policy");
        }

        List<String> unavailableReasons = new ArrayList<>();

        if (policy.ocspCheckEnabled()) {
            RevocationCheckOutcome ocspOutcome = checkOcsp(leaf, issuer);
            if (ocspOutcome.status() == RevocationStatus.REVOKED || ocspOutcome.status() == RevocationStatus.VALID) {
                return ocspOutcome;
            }
            unavailableReasons.add("OCSP: " + ocspOutcome.detail());
        }

        if (policy.crlCheckEnabled()) {
            RevocationCheckOutcome crlOutcome = checkCrl(leaf, issuer);
            if (crlOutcome.status() == RevocationStatus.REVOKED || crlOutcome.status() == RevocationStatus.VALID) {
                return crlOutcome;
            }
            unavailableReasons.add("CRL: " + crlOutcome.detail());
        }

        return new RevocationCheckOutcome(
                RevocationStatus.UNAVAILABLE,
                unavailableReasons.isEmpty() ? "No revocation responder available" : String.join(" | ", unavailableReasons));
    }

    private RevocationCheckOutcome checkCrl(X509Certificate leaf, X509Certificate issuer) {
        List<URI> crlUris = extractCrlUris(leaf);
        if (crlUris.isEmpty()) {
            return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, "No CRL distribution points present");
        }

        List<String> failures = new ArrayList<>();
        for (URI uri : crlUris) {
            try {
                byte[] crlBytes = fetchBytes(uri);
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                X509CRL crl = (X509CRL) cf.generateCRL(new ByteArrayInputStream(crlBytes));

                if (!verifyCrlSignature(crl, issuer)) {
                    failures.add(uri + ": invalid CRL signature");
                    continue;
                }
                String freshnessError = checkFreshnessWindow(crl.getThisUpdate(), crl.getNextUpdate(), Instant.now());
                if (freshnessError != null) {
                    failures.add(uri + ": stale CRL (" + freshnessError + ")");
                    continue;
                }
                if (crl.isRevoked(leaf)) {
                    return new RevocationCheckOutcome(RevocationStatus.REVOKED, "Revoked per CRL " + uri);
                }
                return new RevocationCheckOutcome(RevocationStatus.VALID, "Verified GOOD via CRL " + uri);
            } catch (Exception ex) {
                failures.add(uri + ": " + ex.getMessage());
            }
        }
        return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, String.join("; ", failures));
    }

    private RevocationCheckOutcome checkOcsp(X509Certificate leaf, X509Certificate issuer) {
        List<URI> ocspUris = extractOcspUris(leaf);
        if (ocspUris.isEmpty()) {
            return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, "No OCSP AIA URI present");
        }
        if (issuer == null) {
            return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, "Issuer CA certificate unavailable for OCSP");
        }

        List<String> failures = new ArrayList<>();
        try {
            DigestCalculatorProvider digCalcProvider = new JcaDigestCalculatorProviderBuilder().build();
            CertificateID certId = new CertificateID(
                    digCalcProvider.get(CertificateID.HASH_SHA1),
                    new JcaX509CertificateHolder(issuer),
                    leaf.getSerialNumber());
            OCSPReq ocspReq = new OCSPReqBuilder().addRequest(certId).build();
            byte[] reqBytes = ocspReq.getEncoded();

            for (URI uri : ocspUris) {
                try {
                    HttpRequest request = HttpRequest.newBuilder(uri)
                            .timeout(policy.networkTimeout())
                            .header("Content-Type", "application/ocsp-request")
                            .header("Accept", "application/ocsp-response")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(reqBytes))
                            .build();
                    HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
                    if (response.statusCode() != 200) {
                        failures.add(uri + ": HTTP " + response.statusCode());
                        continue;
                    }

                    OCSPResp ocspResp = new OCSPResp(response.body());
                    if (ocspResp.getStatus() != OCSPResp.SUCCESSFUL) {
                        failures.add(uri + ": OCSP response status=" + ocspResp.getStatus());
                        continue;
                    }

                    Object responseObject = ocspResp.getResponseObject();
                    if (!(responseObject instanceof BasicOCSPResp basicResp)) {
                        failures.add(uri + ": unexpected OCSP payload");
                        continue;
                    }

                    if (!verifyOcspSignature(basicResp, issuer)) {
                        failures.add(uri + ": untrusted OCSP response signature");
                        continue;
                    }

                    boolean matchedCert = false;
                    for (SingleResp singleResp : basicResp.getResponses()) {
                        if (singleResp.getCertID().equals(certId)) {
                            matchedCert = true;
                            String freshnessError = checkFreshnessWindow(
                                    singleResp.getThisUpdate(), singleResp.getNextUpdate(), Instant.now());
                            if (freshnessError != null) {
                                failures.add(uri + ": stale OCSP (" + freshnessError + ")");
                                continue;
                            }
                            CertificateStatus status = singleResp.getCertStatus();
                            if (status == CertificateStatus.GOOD) {
                                return new RevocationCheckOutcome(RevocationStatus.VALID, "Verified GOOD via OCSP " + uri);
                            }
                            if (status instanceof RevokedStatus revokedStatus) {
                                return new RevocationCheckOutcome(
                                        RevocationStatus.REVOKED,
                                        "Revoked via OCSP " + uri + " at " + revokedStatus.getRevocationTime());
                            }
                            failures.add(uri + ": OCSP status UNKNOWN");
                        }
                    }
                    if (!matchedCert) {
                        failures.add(uri + ": OCSP response did not contain requested CertID");
                    }
                } catch (Exception ex) {
                    failures.add(uri + ": " + ex.getMessage());
                }
            }
        } catch (Exception ex) {
            return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, "OCSP request build failed: " + ex.getMessage());
        }

        return new RevocationCheckOutcome(RevocationStatus.UNAVAILABLE, String.join("; ", failures));
    }

    private static String checkFreshnessWindow(Date thisUpdate, Date nextUpdate, Instant now) {
        if (thisUpdate == null) {
            return "missing thisUpdate";
        }
        Instant tu = thisUpdate.toInstant();
        if (tu.isAfter(now.plus(MAX_CLOCK_SKEW))) {
            return "future thisUpdate=" + thisUpdate;
        }
        if (tu.isBefore(now.minus(MAX_REVOCATION_AGE))) {
            return "thisUpdate=" + thisUpdate + " exceeds max age " + MAX_REVOCATION_AGE;
        }
        if (nextUpdate != null && nextUpdate.toInstant().isBefore(now)) {
            return "nextUpdate=" + nextUpdate + " expired";
        }
        return null;
    }

    private boolean isAnchoredInTrustedRoots(List<X509Certificate> chain) {
        if (trustedRoots.isEmpty()) {
            return false;
        }
        X509Certificate last = chain.get(chain.size() - 1);
        for (X509Certificate ca : trustedRoots) {
            if (!isCaCertificate(ca)) {
                continue;
            }
            try {
                ca.checkValidity();
            } catch (Exception ignored) {
                continue;
            }
            int intermediateCasBelowAnchor = Math.max(0, last.equals(ca) ? chain.size() - 2 : chain.size() - 1);
            if (ca.getBasicConstraints() < intermediateCasBelowAnchor) {
                continue;
            }
            if (last.equals(ca) || verifySignature(last, ca)) {
                return true;
            }
        }
        return false;
    }

    private boolean isDirectTrustedRoot(X509Certificate cert) {
        return trustedRoots.stream().anyMatch(ca -> ca.equals(cert));
    }

    private Optional<X509Certificate> resolveIssuerCertificate(
            X509Certificate cert, List<X509Certificate> chain, int certIndex) {
        for (int i = certIndex + 1; i < chain.size(); i++) {
            X509Certificate candidate = chain.get(i);
            if (candidate.getSubjectX500Principal().equals(cert.getIssuerX500Principal())
                    && verifySignature(cert, candidate)) {
                return Optional.of(candidate);
            }
        }
        for (X509Certificate ca : trustedRoots) {
            if (ca.getSubjectX500Principal().equals(cert.getIssuerX500Principal())
                    && verifySignature(cert, ca)) {
                return Optional.of(ca);
            }
        }
        return Optional.empty();
    }

    private boolean verifyCrlSignature(X509CRL crl, X509Certificate issuer) {
        if (issuer != null) {
            try {
                crl.verify(issuer.getPublicKey());
                return true;
            } catch (Exception ignored) {
                // Fall back to configured trusted roots
            }
        }
        for (X509Certificate ca : trustedRoots) {
            try {
                crl.verify(ca.getPublicKey());
                return true;
            } catch (Exception ignored) {
                // Try next trusted root
            }
        }
        return false;
    }

    private boolean verifyOcspSignature(BasicOCSPResp basicResp, X509Certificate issuer) {
        List<X509Certificate> candidates = new ArrayList<>();
        if (issuer != null) {
            candidates.add(issuer);
        }
        candidates.addAll(trustedRoots);
        X509CertificateHolder[] embeddedCerts = basicResp.getCerts();

        for (X509Certificate trustedCandidate : candidates) {
            if (verifyWithCertificate(basicResp, trustedCandidate)) {
                return true;
            }
        }
        if (embeddedCerts != null) {
            for (X509CertificateHolder holder : embeddedCerts) {
                try {
                    CertificateFactory cf = CertificateFactory.getInstance("X.509");
                    X509Certificate embedded = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(holder.getEncoded()));
                    embedded.checkValidity();
                    List<String> eku = embedded.getExtendedKeyUsage();
                    boolean hasOcspSigningEku = eku != null && eku.contains("1.3.6.1.5.5.7.3.9");
                    boolean issuedByKnownCa = candidates.stream().anyMatch(ca -> ca.equals(embedded) || verifySignature(embedded, ca));
                    if (hasOcspSigningEku && issuedByKnownCa && verifyWithCertificate(basicResp, embedded)) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // Continue checking remaining certificates
                }
            }
        }
        return false;
    }

    private boolean verifyWithCertificate(BasicOCSPResp basicResp, X509Certificate verifierCert) {
        try {
            ContentVerifierProvider verifierProvider = new JcaContentVerifierProviderBuilder().build(verifierCert);
            return basicResp.isSignatureValid(verifierProvider);
        } catch (Exception ex) {
            return false;
        }
    }

    private byte[] fetchBytes(URI uri) throws IOException, InterruptedException {
        if (!isAllowedHttpUri(uri)) {
            throw new IOException("Disallowed URI scheme for revocation lookup: " + uri.getScheme());
        }
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(policy.networkTimeout())
                .GET()
                .build();
        HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() != 200) {
            throw new IOException("HTTP " + resp.statusCode() + " fetching " + uri);
        }
        return resp.body();
    }

    private static boolean isAllowedHttpUri(URI uri) {
        if (uri == null || uri.getScheme() == null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase();
        return "http".equals(scheme) || "https".equals(scheme);
    }

    private static List<X509Certificate> loadTrustedRootsFromConfiguredPath(String trustedCaPemPath) {
        if (trustedCaPemPath == null || trustedCaPemPath.isBlank()) {
            return List.of();
        }
        Path path = Path.of(trustedCaPemPath);
        if (!Files.isReadable(path)) {
            log.warn("Configured trusted CA path is not readable: {}", trustedCaPemPath);
            return List.of();
        }
        try {
            String pemContent = Files.readString(path, StandardCharsets.UTF_8);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            List<X509Certificate> roots = new ArrayList<>();
            Matcher matcher = PEM_CERT_PATTERN.matcher(pemContent);
            while (matcher.find()) {
                byte[] der = java.util.Base64.getMimeDecoder().decode(matcher.group(1));
                X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der));
                roots.add(cert);
            }
            if (roots.isEmpty()) {
                for (Certificate cert : cf.generateCertificates(new ByteArrayInputStream(pemContent.getBytes(StandardCharsets.UTF_8)))) {
                    if (cert instanceof X509Certificate x509) {
                        roots.add(x509);
                    }
                }
            }
            return Collections.unmodifiableList(roots);
        } catch (IOException | CertificateException | IllegalArgumentException ex) {
            log.error("Failed loading trusted CAs from {}", trustedCaPemPath, ex);
            return List.of();
        }
    }

    private static List<URI> extractCrlUris(X509Certificate cert) {
        byte[] extValue = cert.getExtensionValue(Extension.cRLDistributionPoints.getId());
        if (extValue == null) {
            return List.of();
        }
        List<URI> uris = new ArrayList<>();
        try (ASN1InputStream octIn = new ASN1InputStream(extValue)) {
            ASN1OctetString oct = (ASN1OctetString) octIn.readObject();
            try (ASN1InputStream dpIn = new ASN1InputStream(oct.getOctets())) {
                CRLDistPoint distPoint = CRLDistPoint.getInstance(dpIn.readObject());
                for (DistributionPoint dp : distPoint.getDistributionPoints()) {
                    DistributionPointName dpn = dp.getDistributionPoint();
                    if (dpn != null && dpn.getType() == DistributionPointName.FULL_NAME) {
                        GeneralNames names = GeneralNames.getInstance(dpn.getName());
                        for (GeneralName gn : names.getNames()) {
                            if (gn.getTagNo() == GeneralName.uniformResourceIdentifier) {
                                URI uri = URI.create(gn.getName().toString());
                                if (isAllowedHttpUri(uri)) {
                                    uris.add(uri);
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Failed parsing CRL distribution points extension", ex);
        }
        return uris;
    }

    private static List<URI> extractOcspUris(X509Certificate cert) {
        byte[] extValue = cert.getExtensionValue(Extension.authorityInfoAccess.getId());
        if (extValue == null) {
            return List.of();
        }
        List<URI> uris = new ArrayList<>();
        try (ASN1InputStream octIn = new ASN1InputStream(extValue)) {
            ASN1OctetString oct = (ASN1OctetString) octIn.readObject();
            try (ASN1InputStream aiaIn = new ASN1InputStream(oct.getOctets())) {
                AuthorityInformationAccess aia = AuthorityInformationAccess.getInstance(aiaIn.readObject());
                for (AccessDescription ad : aia.getAccessDescriptions()) {
                    if (AccessDescription.id_ad_ocsp.equals(ad.getAccessMethod())
                            && ad.getAccessLocation().getTagNo() == GeneralName.uniformResourceIdentifier) {
                        URI uri = URI.create(ad.getAccessLocation().getName().toString());
                        if (isAllowedHttpUri(uri)) {
                            uris.add(uri);
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Failed parsing AuthorityInfoAccess OCSP extension", ex);
        }
        return uris;
    }

    private static boolean verifySignature(X509Certificate cert, X509Certificate issuer) {
        try {
            cert.verify(issuer.getPublicKey());
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean isCaCertificate(X509Certificate cert) {
        if (cert.getBasicConstraints() < 0) {
            return false;
        }
        boolean[] keyUsage = cert.getKeyUsage();
        return keyUsage == null || (keyUsage.length > 5 && keyUsage[5]);
    }

    private static String sha256Fingerprint(X509Certificate cert) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(cert.getEncoded()));
        } catch (Exception ex) {
            return "";
        }
    }

    public enum RevocationStatus {
        VALID,
        REVOKED,
        UNKNOWN,
        UNAVAILABLE
    }

    public record RevocationCheckOutcome(RevocationStatus status, String detail) {}

    public record RevocationPolicy(
            String trustedCaPemPath,
            boolean crlCheckEnabled,
            boolean ocspCheckEnabled,
            boolean failClosedOnUnavailable,
            Duration networkTimeout) {

        public RevocationPolicy {
            if (networkTimeout == null || networkTimeout.isNegative() || networkTimeout.isZero()) {
                networkTimeout = Duration.ofSeconds(2);
            }
        }

        public static RevocationPolicy failClosed(String trustedCaPemPath) {
            return new RevocationPolicy(trustedCaPemPath, true, true, true, Duration.ofSeconds(2));
        }

        public static RevocationPolicy softFail(String trustedCaPemPath) {
            return new RevocationPolicy(trustedCaPemPath, true, true, false, Duration.ofSeconds(2));
        }
    }

    public record ValidationResult(
            boolean valid,
            String errorCode,
            String errorMessage,
            RevocationStatus revocationStatus,
            boolean softFailUsed,
            String certificateFingerprintSha256,
            String subjectDn,
            List<String> errors) {

        static ValidationResult rejected(String code, String message, RevocationStatus status, List<String> errors) {
            return new ValidationResult(false, code, message, status, false, null, null, errors);
        }
    }
}
