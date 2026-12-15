package com.careerflow;

import com.careerflow.service.LoginAttemptService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LoginAttemptServiceTest {

    @Test
    void testBlocksAfterFiveFailures() {
        LoginAttemptService service = new LoginAttemptService();
        String key = "user@careerflow.dev|10.0.0.1";
        for (int i = 0; i < 5; i++) {
            assertFalse(service.isBlocked(key));
            service.recordFailure(key);
        }
        assertTrue(service.isBlocked(key));
        assertFalse(service.isBlocked("other@careerflow.dev|10.0.0.1"));
    }

    @Test
    void testSuccessResetsCounter() {
        LoginAttemptService service = new LoginAttemptService();
        String key = "user@careerflow.dev|10.0.0.1";
        for (int i = 0; i < 4; i++) service.recordFailure(key);
        service.recordSuccess(key);
        service.recordFailure(key);
        assertFalse(service.isBlocked(key));
    }
}
