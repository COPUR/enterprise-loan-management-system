package com.enterprise.openfinance.domain.port.output;



import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Port interface for consent analytics operations.
 * This follows hexagonal architecture - the domain defines the interface,
 * infrastructure implements it.
 */
public interface ConsentAnalyticsPort {
    
    CompletableFuture<ConsentMetricsSummary> getConsentMetrics(String participantId, 
                                                               LocalDate fromDate, 
                                                               LocalDate toDate);
    
    CompletableFuture<List<UsageAnalytics>> getUsageAnalytics(String participantId,
                                                              String scope,
                                                              LocalDate fromDate, 
                                                              LocalDate toDate);
    
    CompletableFuture<CustomerConsentPattern> getCustomerConsentPattern(String customerId);
    
    CompletableFuture<ComplianceReport> generateComplianceReport(LocalDate reportDate);
    
    CompletableFuture<List<SecurityIncident>> getSecurityIncidents(LocalDate fromDate,
                                                                   LocalDate toDate,
                                                                   String severity);
    
    CompletableFuture<Map<String, Object>> getRealTimeMetrics();
    
    // Domain DTOs for analytics
    record ConsentMetricsSummary(int totalActive, int totalExpired, int totalRevoked) {}
    record UsageAnalytics(String scope, long accessCount, LocalDate date) {}
    record CustomerConsentPattern(String customerId, List<String> frequentScopes, String riskLevel) {}
    record ComplianceReport(LocalDate date, int totalViolations, boolean passed) {}
    record SecurityIncident(LocalDate date, String severity, String description) {}
}