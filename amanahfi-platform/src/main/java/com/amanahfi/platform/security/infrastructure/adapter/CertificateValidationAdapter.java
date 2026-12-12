package com.amanahfi.platform.security.infrastructure.adapter;

import com.amanahfi.platform.security.domain.ClientCertificate;
import com.amanahfi.platform.security.port.out.CertificateValidationPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.security.auth.x500.X500Principal;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * mTLS certificate validation adapter implementation
 */
@Component
@Slf4j
public class CertificateValidationAdapter implements CertificateValidationPort {

    private final String trustedCaPath;
    private final boolean crlCheckEnabled;
    private final boolean ocspCheckEnabled;
    private final boolean requireClientAuth;
    private final boolean failClosedOnUnavailable;

    private static final Pattern PEM_CERT_PATTERN = Pattern.compile(
        "-----BEGIN CERTIFICATE-----\\s*(.+?)\\s*-----END CERTIFICATE-----",
        Pattern.DOTALL);

    private final CertificateFactory certificateFactory;
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    private final List<X509Certificate> trustedCAs;

    public CertificateValidationAdapter() {
        this("/etc/ssl/certs/trusted-ca.pem", true, true, true, true);
    }

    @Autowired
    public CertificateValidationAdapter(
            @Value("${amanahfi.security.mtls.trusted-ca-path:/etc/ssl/certs/trusted-ca.pem}") String trustedCaPath,
            @Value("${amanahfi.security.mtls.crl-check-enabled:true}") boolean crlCheckEnabled,
            @Value("${amanahfi.security.mtls.ocsp-check-enabled:true}") boolean ocspCheckEnabled,
            @Value("${amanahfi.security.mtls.require-client-auth:true}") boolean requireClientAuth,
            @Value("${amanahfi.security.mtls.fail-closed:true}") boolean failClosedOnUnavailable) {
        this.trustedCaPath = trustedCaPath;
        this.crlCheckEnabled = crlCheckEnabled;
        this.ocspCheckEnabled = ocspCheckEnabled;
        this.requireClientAuth = requireClientAuth;
        this.failClosedOnUnavailable = failClosedOnUnavailable;
        try {
            this.certificateFactory = CertificateFactory.getInstance("X.509");
            this.trustedCAs = loadTrustedCAs();
        } catch (CertificateException e) {
            log.error("Failed to initialize certificate factory", e);
            throw new RuntimeException("Failed to initialize certificate validation", e);
        }
    }
    
    @Override
    public CertificateValidationResult validateCertificateChain(List<X509Certificate> certificateChain) {
        log.debug("Validating certificate chain with {} certificates", certificateChain.size());
        
        List<String> validationErrors = new ArrayList<>();
        
        try {
            // Validate each certificate in the chain
            for (int i = 0; i < certificateChain.size(); i++) {
                X509Certificate cert = certificateChain.get(i);
                if (!isTemporallyValid(cert, Instant.now())) {
                    validationErrors.add("Certificate " + i + " is expired or not yet valid");
                }
                if (i == 0 && requireClientAuth && !hasValidKeyUsage(cert, KeyUsage.DIGITAL_SIGNATURE)) {
                    validationErrors.add("Leaf certificate does not have required key usage for client authentication");
                }
                if (i > 0 && cert.getBasicConstraints() < 0) {
                    validationErrors.add("Intermediate/root certificate " + i + " is not a CA certificate");
                }
                if (i < certificateChain.size() - 1) {
                    X509Certificate issuer = certificateChain.get(i + 1);
                    if (!isValidIssuer(cert, issuer)) {
                        validationErrors.add("Certificate " + i + " is not properly signed by issuer");
                    }
                }
            }

            // Validate chain to trusted root
            if (!isChainTrusted(certificateChain)) {
                validationErrors.add("Certificate chain does not lead to a trusted root CA");
            }

            // Prevent pre-trust SSRF: only run revocation checks on every non-root cert once chain trust & validity pass
            X509Certificate leafCert = certificateChain.get(0);
            if (validationErrors.isEmpty()) {
                for (int i = 0; i < certificateChain.size(); i++) {
                    X509Certificate cert = certificateChain.get(i);
                    if (isDirectTrustedRoot(cert)) {
                        continue;
                    }
                    List<X509Certificate> subChain = certificateChain.subList(i, certificateChain.size());
                    RevocationStatus revocationStatus = checkRevocationStatus(cert, subChain);
                    if (revocationStatus == RevocationStatus.REVOKED) {
                        validationErrors.add("Certificate at index " + i + " has been revoked");
                        break;
                    }
                    if ((revocationStatus == RevocationStatus.UNKNOWN || revocationStatus == RevocationStatus.UNAVAILABLE)
                            && failClosedOnUnavailable && (crlCheckEnabled || ocspCheckEnabled)) {
                        validationErrors.add("Certificate revocation status could not be determined at index " + i);
                        break;
                    }
                }
            }
            CertificateInfo certInfo = extractCertificateInfo(leafCert);
            
            boolean isValid = validationErrors.isEmpty();
            
            log.debug("Certificate chain validation result: {}", isValid ? "VALID" : "INVALID");
            
            return new CertificateValidationResult(
                isValid,
                isValid ? null : "VALIDATION_FAILED",
                isValid ? null : "Certificate chain validation failed",
                validationErrors,
                certInfo
            );
            
        } catch (Exception e) {
            log.error("Error validating certificate chain", e);
            
            return new CertificateValidationResult(
                false,
                "VALIDATION_ERROR",
                "Certificate chain validation error: " + e.getMessage(),
                List.of(e.getMessage()),
                null
            );
        }
    }
    
    @Override
    public CertificateValidationResult validateCertificate(X509Certificate certificate) {
        log.debug("Validating single certificate: {}", certificate.getSubjectX500Principal().getName());
        
        List<String> validationErrors = new ArrayList<>();
        
        try {
            // Check certificate validity period
            if (!isTemporallyValid(certificate, Instant.now())) {
                validationErrors.add("Certificate is expired or not yet valid");
            }
            
            // Check certificate trust signature against configured trusted CAs (never accept arbitrary self-signed)
            boolean signatureValid = false;
            for (X509Certificate trustedCA : trustedCAs) {
                try {
                    certificate.verify(trustedCA.getPublicKey());
                    signatureValid = true;
                    break;
                } catch (Exception ignored) {
                    // Continue to next CA
                }
            }
            if (!signatureValid) {
                validationErrors.add("Certificate is not signed by a trusted root CA");
            }

            // Prevent pre-trust SSRF: only query CRL/OCSP once certificate trust & validity succeed
            if (validationErrors.isEmpty()) {
                RevocationStatus revocationStatus = checkRevocationStatus(certificate);
                if (revocationStatus == RevocationStatus.REVOKED) {
                    validationErrors.add("Certificate has been revoked");
                } else if ((revocationStatus == RevocationStatus.UNKNOWN || revocationStatus == RevocationStatus.UNAVAILABLE)
                        && failClosedOnUnavailable && (crlCheckEnabled || ocspCheckEnabled)) {
                    validationErrors.add("Certificate revocation status could not be determined");
                }
            }
            
            // Check key usage for client authentication
            if (requireClientAuth && !hasValidKeyUsage(certificate, KeyUsage.DIGITAL_SIGNATURE)) {
                validationErrors.add("Certificate does not have required key usage for client authentication");
            }
            
            // Extract certificate information
            CertificateInfo certInfo = extractCertificateInfo(certificate);
            
            boolean isValid = validationErrors.isEmpty();
            
            log.debug("Certificate validation result: {}", isValid ? "VALID" : "INVALID");
            
            return new CertificateValidationResult(
                isValid,
                isValid ? null : "VALIDATION_FAILED",
                isValid ? null : "Certificate validation failed",
                validationErrors,
                certInfo
            );
            
        } catch (Exception e) {
            log.error("Error validating certificate", e);
            
            return new CertificateValidationResult(
                false,
                "VALIDATION_ERROR",
                "Certificate validation error: " + e.getMessage(),
                List.of(e.getMessage()),
                null
            );
        }
    }
    
    @Override
    public RevocationStatus checkRevocationStatus(X509Certificate certificate) {
        return checkRevocationStatus(certificate, List.of(certificate));
    }

    private RevocationStatus checkRevocationStatus(X509Certificate certificate, List<X509Certificate> chainContext) {
        log.debug("Checking revocation status for certificate: {}",
            certificate.getSubjectX500Principal().getName());

        try {
            // Check CRL first if enabled; fall through to OCSP if status is UNKNOWN or UNAVAILABLE
            if (crlCheckEnabled) {
                RevocationStatus crlStatus = checkCRLStatus(certificate, chainContext);
                if (crlStatus == RevocationStatus.VALID || crlStatus == RevocationStatus.REVOKED) {
                    return crlStatus;
                }
            }

            // Check OCSP if enabled
            if (ocspCheckEnabled) {
                RevocationStatus ocspStatus = checkOCSPStatus(certificate, chainContext);
                if (ocspStatus == RevocationStatus.VALID || ocspStatus == RevocationStatus.REVOKED) {
                    return ocspStatus;
                }
            }

            log.warn("Revocation status could not be determined (failClosed={})", failClosedOnUnavailable);
            return RevocationStatus.UNAVAILABLE;

        } catch (Exception e) {
            log.error("Error checking revocation status", e);
            return RevocationStatus.UNKNOWN;
        }
    }
    
    @Override
    public boolean isTrustedCA(X509Certificate certificate) {
        try {
            for (X509Certificate trustedCA : trustedCAs) {
                if (certificate.equals(trustedCA)) {
                    return true;
                }
                
                // Check if certificate is issued by trusted CA
                try {
                    certificate.verify(trustedCA.getPublicKey());
                    return true;
                } catch (Exception ignored) {
                    // Continue to next CA
                }
            }
            
            return false;
            
        } catch (Exception e) {
            log.error("Error checking trusted CA status", e);
            return false;
        }
    }
    
    @Override
    public ClientCertificate extractCertificateInfo(X509Certificate certificate) {
        try {
            String subject = certificate.getSubjectX500Principal().getName();
            String issuer = certificate.getIssuerX500Principal().getName();
            String serialNumber = certificate.getSerialNumber().toString();
            String fingerprint = getCertificateFingerprint(certificate, "SHA-256");
            
            return ClientCertificate.builder()
                .subject(subject)
                .issuer(issuer)
                .serialNumber(serialNumber)
                .notBefore(certificate.getNotBefore().toInstant())
                .notAfter(certificate.getNotAfter().toInstant())
                .fingerprint(fingerprint)
                .algorithm(certificate.getSigAlgName())
                .keyUsages(extractKeyUsages(certificate))
                .extendedKeyUsages(extractExtendedKeyUsages(certificate))
                .subjectAlternativeNames(extractSubjectAlternativeNames(certificate))
                .build();
            
        } catch (Exception e) {
            log.error("Error extracting certificate information", e);
            throw new RuntimeException("Failed to extract certificate information", e);
        }
    }
    
    @Override
    public boolean isValidForPurpose(X509Certificate certificate, CertificatePurpose purpose) {
        try {
            switch (purpose) {
                case CLIENT_AUTHENTICATION -> {
                    return hasValidKeyUsage(certificate, KeyUsage.DIGITAL_SIGNATURE) &&
                           hasExtendedKeyUsage(certificate, "1.3.6.1.5.5.7.3.2"); // Client Authentication OID
                }
                case SERVER_AUTHENTICATION -> {
                    return hasValidKeyUsage(certificate, KeyUsage.DIGITAL_SIGNATURE, KeyUsage.KEY_ENCIPHERMENT) &&
                           hasExtendedKeyUsage(certificate, "1.3.6.1.5.5.7.3.1"); // Server Authentication OID
                }
                case CODE_SIGNING -> {
                    return hasValidKeyUsage(certificate, KeyUsage.DIGITAL_SIGNATURE) &&
                           hasExtendedKeyUsage(certificate, "1.3.6.1.5.5.7.3.3"); // Code Signing OID
                }
                case EMAIL_PROTECTION -> {
                    return hasValidKeyUsage(certificate, KeyUsage.DIGITAL_SIGNATURE, KeyUsage.KEY_ENCIPHERMENT) &&
                           hasExtendedKeyUsage(certificate, "1.3.6.1.5.5.7.3.4"); // Email Protection OID
                }
                default -> {
                    return false;
                }
            }
        } catch (Exception e) {
            log.error("Error checking certificate purpose", e);
            return false;
        }
    }
    
    @Override
    public boolean isTemporallyValid(X509Certificate certificate, Instant checkTime) {
        try {
            Date notBefore = certificate.getNotBefore();
            Date notAfter = certificate.getNotAfter();
            Date checkDate = Date.from(checkTime);
            
            return !checkDate.before(notBefore) && !checkDate.after(notAfter);
            
        } catch (Exception e) {
            log.error("Error checking certificate temporal validity", e);
            return false;
        }
    }
    
    @Override
    public boolean isValidSubject(X509Certificate certificate, String expectedSubject) {
        try {
            String actualSubject = certificate.getSubjectX500Principal().getName();
            return actualSubject.equals(expectedSubject);
            
        } catch (Exception e) {
            log.error("Error validating certificate subject", e);
            return false;
        }
    }
    
    @Override
    public String getCertificateFingerprint(X509Certificate certificate, String algorithm) {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] fingerprint = digest.digest(certificate.getEncoded());
            
            StringBuilder sb = new StringBuilder();
            for (byte b : fingerprint) {
                sb.append(String.format("%02X", b));
            }
            
            return sb.toString();
            
        } catch (Exception e) {
            log.error("Error calculating certificate fingerprint", e);
            throw new RuntimeException("Failed to calculate certificate fingerprint", e);
        }
    }
    
    @Override
    public boolean hasValidKeyUsage(X509Certificate certificate, KeyUsage... requiredUsages) {
        try {
            boolean[] keyUsage = certificate.getKeyUsage();
            if (keyUsage == null) {
                return false;
            }
            
            for (KeyUsage required : requiredUsages) {
                int index = getKeyUsageIndex(required);
                if (index >= keyUsage.length || !keyUsage[index]) {
                    return false;
                }
            }
            
            return true;
            
        } catch (Exception e) {
            log.error("Error checking key usage", e);
            return false;
        }
    }
    
    @Override
    public List<X509Certificate> getTrustedCAs() {
        return new ArrayList<>(trustedCAs);
    }
    
    // Helper methods
    
    private List<X509Certificate> loadTrustedCAs() {
        if (trustedCaPath == null || trustedCaPath.isBlank()) {
            return new ArrayList<>();
        }
        Path path = Path.of(trustedCaPath);
        if (!Files.isReadable(path)) {
            log.warn("Configured trusted CA path is not readable: {}", trustedCaPath);
            return new ArrayList<>();
        }
        try {
            String pem = Files.readString(path, StandardCharsets.UTF_8);
            List<X509Certificate> loaded = new ArrayList<>();
            Matcher matcher = PEM_CERT_PATTERN.matcher(pem);
            while (matcher.find()) {
                byte[] der = Base64.getMimeDecoder().decode(matcher.group(1));
                loaded.add((X509Certificate) certificateFactory.generateCertificate(new ByteArrayInputStream(der)));
            }
            if (loaded.isEmpty()) {
                for (Certificate cert : certificateFactory.generateCertificates(new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)))) {
                    if (cert instanceof X509Certificate x509) {
                        loaded.add(x509);
                    }
                }
            }
            return loaded;
        } catch (Exception e) {
            log.error("Failed loading trusted CAs from {}", trustedCaPath, e);
            return new ArrayList<>();
        }
    }
    
    private boolean isValidIssuer(X509Certificate certificate, X509Certificate issuer) {
        try {
            certificate.verify(issuer.getPublicKey());
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    
    private boolean isChainTrusted(List<X509Certificate> certificateChain) {
        if (certificateChain.isEmpty()) {
            return false;
        }
        
        X509Certificate rootCert = certificateChain.get(certificateChain.size() - 1);
        return isTrustedCA(rootCert);
    }
    
    private boolean isDirectTrustedRoot(X509Certificate cert) {
        return trustedCAs.stream().anyMatch(ca -> ca.equals(cert));
    }

    private RevocationStatus checkCRLStatus(X509Certificate certificate, List<X509Certificate> chainContext) {
        byte[] cdpExt = certificate.getExtensionValue("2.5.29.31");
        if (cdpExt == null || (trustedCAs.isEmpty() && chainContext.size() <= 1)) {
            return RevocationStatus.UNAVAILABLE;
        }
        List<X509Certificate> candidateIssuers = new ArrayList<>();
        if (chainContext.size() > 1) {
            candidateIssuers.addAll(chainContext.subList(1, chainContext.size()));
        }
        candidateIssuers.addAll(trustedCAs);
        Instant now = Instant.now();
        try {
            for (URI crlUri : extractUrisFromExtension(cdpExt)) {
                byte[] bytes = fetchHttpBytes(crlUri);
                if (bytes == null) {
                    continue;
                }
                X509CRL crl = (X509CRL) certificateFactory.generateCRL(new ByteArrayInputStream(bytes));
                if (crl.getThisUpdate() == null
                        || crl.getThisUpdate().toInstant().isAfter(now.plusSeconds(300))
                        || crl.getThisUpdate().toInstant().isBefore(now.minus(Duration.ofHours(24)))) {
                    continue;
                }
                if (crl.getNextUpdate() != null && crl.getNextUpdate().toInstant().isBefore(now)) {
                    continue;
                }
                boolean verified = false;
                for (X509Certificate ca : candidateIssuers) {
                    try {
                        crl.verify(ca.getPublicKey());
                        verified = true;
                        break;
                    } catch (Exception ignored) {
                        // Try next CA
                    }
                }
                if (!verified) {
                    continue;
                }
                return crl.isRevoked(certificate) ? RevocationStatus.REVOKED : RevocationStatus.VALID;
            }
            return RevocationStatus.UNAVAILABLE;
        } catch (Exception e) {
            log.warn("CRL check failed for serial={}", certificate.getSerialNumber(), e);
            return RevocationStatus.UNAVAILABLE;
        }
    }

    private RevocationStatus checkOCSPStatus(X509Certificate certificate, List<X509Certificate> chainContext) {
        if (trustedCAs.isEmpty()) {
            return RevocationStatus.UNAVAILABLE;
        }
        try {
            Set<TrustAnchor> anchors = trustedCAs.stream()
                .map(ca -> new TrustAnchor(ca, null))
                .collect(Collectors.toSet());
            List<X509Certificate> nonRootCerts = new ArrayList<>();
            for (X509Certificate c : chainContext) {
                if (!isDirectTrustedRoot(c)) {
                    nonRootCerts.add(c);
                }
            }
            if (nonRootCerts.isEmpty()) {
                nonRootCerts.add(certificate);
            }
            CertPath certPath = certificateFactory.generateCertPath(nonRootCerts);
            PKIXParameters params = new PKIXParameters(anchors);
            CertPathValidator cpv = CertPathValidator.getInstance("PKIX");
            PKIXRevocationChecker revocationChecker = (PKIXRevocationChecker) cpv.getRevocationChecker();
            EnumSet<PKIXRevocationChecker.Option> options = EnumSet.of(PKIXRevocationChecker.Option.NO_FALLBACK);
            if (!failClosedOnUnavailable) {
                options.add(PKIXRevocationChecker.Option.SOFT_FAIL);
            }
            revocationChecker.setOptions(options);
            params.addCertPathChecker(revocationChecker);
            cpv.validate(certPath, params);
            return RevocationStatus.VALID;
        } catch (CertPathValidatorException ex) {
            if (ex.getReason() == CertPathValidatorException.BasicReason.REVOKED) {
                return RevocationStatus.REVOKED;
            }
            if (ex.getReason() == CertPathValidatorException.BasicReason.UNDETERMINED_REVOCATION_STATUS) {
                return RevocationStatus.UNAVAILABLE;
            }
            return RevocationStatus.UNKNOWN;
        } catch (Exception e) {
            log.warn("OCSP PKIX check failed for serial={}", certificate.getSerialNumber(), e);
            return RevocationStatus.UNAVAILABLE;
        }
    }

    private byte[] fetchHttpBytes(URI uri) {
        try {
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                return null;
            }
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2)).GET().build();
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            return resp.statusCode() == 200 ? resp.body() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private List<URI> extractUrisFromExtension(byte[] rawExtension) {
        String text = new String(rawExtension, StandardCharsets.ISO_8859_1);
        List<URI> uris = new ArrayList<>();
        Matcher matcher = Pattern.compile("https?://[\\x21-\\x7E]+").matcher(text);
        while (matcher.find()) {
            try {
                uris.add(URI.create(matcher.group()));
            } catch (IllegalArgumentException ignored) {
                // Skip non-URI substrings
            }
        }
        return uris;
    }
    
    private CertificateInfo extractCertificateInfo(X509Certificate certificate) {
        String subject = certificate.getSubjectX500Principal().getName();
        String issuer = certificate.getIssuerX500Principal().getName();
        String serialNumber = certificate.getSerialNumber().toString();
        Instant notBefore = certificate.getNotBefore().toInstant();
        Instant notAfter = certificate.getNotAfter().toInstant();
        String fingerprint = getCertificateFingerprint(certificate, "SHA-256");
        String algorithm = certificate.getSigAlgName();
        List<String> keyUsages = extractKeyUsages(certificate);
        List<String> extendedKeyUsages = extractExtendedKeyUsages(certificate);
        List<String> subjectAlternativeNames = extractSubjectAlternativeNames(certificate);
        
        return new CertificateInfo(
            subject, issuer, serialNumber, notBefore, notAfter, 
            fingerprint, algorithm, keyUsages, extendedKeyUsages, subjectAlternativeNames
        );
    }
    
    private List<String> extractKeyUsages(X509Certificate certificate) {
        boolean[] keyUsage = certificate.getKeyUsage();
        if (keyUsage == null) {
            return new ArrayList<>();
        }
        
        List<String> usages = new ArrayList<>();
        String[] keyUsageNames = {
            "DIGITAL_SIGNATURE", "NON_REPUDIATION", "KEY_ENCIPHERMENT", "DATA_ENCIPHERMENT",
            "KEY_AGREEMENT", "KEY_CERT_SIGN", "CRL_SIGN", "ENCIPHER_ONLY", "DECIPHER_ONLY"
        };
        
        for (int i = 0; i < Math.min(keyUsage.length, keyUsageNames.length); i++) {
            if (keyUsage[i]) {
                usages.add(keyUsageNames[i]);
            }
        }
        
        return usages;
    }
    
    private List<String> extractExtendedKeyUsages(X509Certificate certificate) {
        try {
            List<String> extendedKeyUsage = certificate.getExtendedKeyUsage();
            return extendedKeyUsage != null ? new ArrayList<>(extendedKeyUsage) : new ArrayList<>();
        } catch (Exception e) {
            log.error("Error extracting extended key usage", e);
            return new ArrayList<>();
        }
    }
    
    private List<String> extractSubjectAlternativeNames(X509Certificate certificate) {
        try {
            Collection<List<?>> sans = certificate.getSubjectAlternativeNames();
            if (sans == null) {
                return new ArrayList<>();
            }
            
            return sans.stream()
                .map(san -> san.get(1).toString())
                .collect(Collectors.toList());
                
        } catch (Exception e) {
            log.error("Error extracting subject alternative names", e);
            return new ArrayList<>();
        }
    }
    
    private boolean hasExtendedKeyUsage(X509Certificate certificate, String oid) {
        try {
            List<String> extendedKeyUsage = certificate.getExtendedKeyUsage();
            return extendedKeyUsage != null && extendedKeyUsage.contains(oid);
        } catch (Exception e) {
            log.error("Error checking extended key usage", e);
            return false;
        }
    }
    
    private int getKeyUsageIndex(KeyUsage keyUsage) {
        return switch (keyUsage) {
            case DIGITAL_SIGNATURE -> 0;
            case NON_REPUDIATION -> 1;
            case KEY_ENCIPHERMENT -> 2;
            case DATA_ENCIPHERMENT -> 3;
            case KEY_AGREEMENT -> 4;
            case KEY_CERT_SIGN -> 5;
            case CRL_SIGN -> 6;
            case ENCIPHER_ONLY -> 7;
            case DECIPHER_ONLY -> 8;
        };
    }
}