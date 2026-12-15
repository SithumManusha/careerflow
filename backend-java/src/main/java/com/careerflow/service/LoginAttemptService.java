package com.careerflow.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Brute-force protection for the login endpoint.
 * After MAX_FAILURES failed logins for the same email + client within the
 * window, further attempts are blocked until the window expires.
 * A successful login clears the counter.
 */
@Service
public class LoginAttemptService {

    static final int MAX_FAILURES = 5;
    static final long WINDOW_MILLIS = 15 * 60_000L;

    private record Attempts(int failures, long windowStart) {}

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    public boolean isBlocked(String key) {
        Attempts a = attempts.get(key);
        if (a == null) return false;
        if (System.currentTimeMillis() - a.windowStart() > WINDOW_MILLIS) {
            attempts.remove(key, a);
            return false;
        }
        return a.failures() >= MAX_FAILURES;
    }

    public void recordFailure(String key) {
        long now = System.currentTimeMillis();
        attempts.compute(key, (k, a) -> {
            if (a == null || now - a.windowStart() > WINDOW_MILLIS) {
                return new Attempts(1, now);
            }
            return new Attempts(a.failures() + 1, a.windowStart());
        });
        // Keep memory bounded if someone sprays many keys
        if (attempts.size() > 10_000) {
            attempts.entrySet().removeIf(e -> now - e.getValue().windowStart() > WINDOW_MILLIS);
        }
    }

    public void recordSuccess(String key) {
        attempts.remove(key);
    }
}
