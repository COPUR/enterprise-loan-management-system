package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class CbdcFundRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final int maxRequestsPerMinute;
    private final int maxTrackedKeys;
    private final Clock clock;
    private final ConcurrentHashMap<String, WindowCounter> windows = new ConcurrentHashMap<>();

    @Autowired
    public CbdcFundRateLimiter(
            @Value("${amanahfi.cbdc.journeys.rate-limit.fund-per-minute:60}") int maxRequestsPerMinute,
            @Value("${amanahfi.cbdc.journeys.rate-limit.max-tracked-keys:10000}") int maxTrackedKeys,
            Clock clock
    ) {
        this.maxRequestsPerMinute = Math.max(1, maxRequestsPerMinute);
        this.maxTrackedKeys = Math.max(100, maxTrackedKeys);
        this.clock = clock;
    }

    public void checkAndConsume(String principalSubject, String walletId) {
        Instant now = Instant.now(clock);
        if (windows.size() >= maxTrackedKeys) {
            Instant cutoff = now.minus(WINDOW);
            windows.entrySet().removeIf(entry -> entry.getValue().windowStart().isBefore(cutoff));
            while (windows.size() >= maxTrackedKeys) {
                String oldestKey = windows.entrySet().stream()
                        .min(java.util.Comparator.comparing(e -> e.getValue().windowStart()))
                        .map(java.util.Map.Entry::getKey)
                        .orElse(null);
                if (oldestKey == null) {
                    break;
                }
                windows.remove(oldestKey);
            }
        }
        String key = (principalSubject == null ? "" : principalSubject) + "|" + (walletId == null ? "" : walletId);
        WindowCounter updated = windows.compute(key, (ignored, current) -> {
            if (current == null || current.windowStart().plus(WINDOW).isBefore(now)) {
                return new WindowCounter(now, 1);
            }
            return new WindowCounter(current.windowStart(), current.count() + 1);
        });
        if (updated.count() > maxRequestsPerMinute) {
            throw new CbdcJourneyException(429, "rate_limit_exceeded",
                    "Wallet funding rate limit exceeded (" + maxRequestsPerMinute + " requests/min)");
        }
    }

    private record WindowCounter(Instant windowStart, int count) {
    }
}
