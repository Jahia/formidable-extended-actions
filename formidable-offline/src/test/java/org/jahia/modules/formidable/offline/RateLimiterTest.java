package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimiterTest {

    /** A clock the test moves. */
    private static final class Tick extends Clock {
        private long millis = 1_000_000L;

        void advance(Duration by) {
            millis += by.toMillis();
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }
    }

    @Test
    void allowsUpToTheLimitThenRefuses() {
        Tick clock = new Tick();
        RateLimiter limiter = new RateLimiter(clock, Duration.ofMinutes(1));
        assertTrue(limiter.allow("a", 2));
        assertTrue(limiter.allow("a", 2));
        assertFalse(limiter.allow("a", 2));
    }

    @Test
    void keysAreIndependent() {
        RateLimiter limiter = new RateLimiter(new Tick(), Duration.ofMinutes(1));
        assertTrue(limiter.allow("a", 1));
        assertFalse(limiter.allow("a", 1));
        assertTrue(limiter.allow("b", 1));
    }

    @Test
    void aNewWindowRestoresTheBudget() {
        Tick clock = new Tick();
        RateLimiter limiter = new RateLimiter(clock, Duration.ofMinutes(1));
        assertTrue(limiter.allow("a", 1));
        assertFalse(limiter.allow("a", 1));
        clock.advance(Duration.ofSeconds(59));
        assertFalse(limiter.allow("a", 1));
        clock.advance(Duration.ofSeconds(2));
        assertTrue(limiter.allow("a", 1));
    }

    @Test
    void aLimitOfZeroAllowsNothing() {
        RateLimiter limiter = new RateLimiter(new Tick(), Duration.ofMinutes(1));
        assertFalse(limiter.allow("a", 0));
        assertFalse(limiter.allow("a", -1));
    }

    @Test
    void theMapStaysBounded() {
        RateLimiter limiter = new RateLimiter(new Tick(), Duration.ofHours(1));
        for (int i = 0; i < RateLimiter.MAX_KEYS + 500; i++) {
            limiter.allow("k" + i, 1);
        }
        assertTrue(limiter.size() <= RateLimiter.MAX_KEYS);
        assertEquals(true, limiter.allow("fresh", 1));
    }
}
