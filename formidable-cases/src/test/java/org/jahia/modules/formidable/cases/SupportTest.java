package org.jahia.modules.formidable.cases;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Group resolution, the repository's literal escaping, the limiter's bounds and the link paths. */
class SupportTest {

    private static final List<String> PATHS = List.of("/groups/managers", "/sites/shop/groups/managers", "/sites/shop/groups/ops",
            "/sites/other/groups/ops2");

    @Test
    void aNameMeansTheGlobalGroupWhenThereIsOneElseTheSitesGroup() {
        // a global "managers" exists: the user's membership of the site's group of the same name is dropped
        Actor withGlobal = Actor.resolved("u", PATHS, "shop", "managers"::equals);
        assertEquals(Set.of("/groups/managers", "/sites/shop/groups/ops", "/sites/other/groups/ops2"), withGlobal.groupPaths());
        assertTrue(withGlobal.isMember("shop", "managers"));
        assertTrue(withGlobal.isMember("shop", "ops"));
        assertEquals(Set.of("managers", "ops"), withGlobal.groupNames("shop"));

        // only the site's group of that name is the user's: with a global one that the user is not in, no membership
        Actor onlySite = Actor.resolved("u", List.of("/sites/shop/groups/managers"), "shop", "managers"::equals);
        assertFalse(onlySite.isMember("shop", "managers"), "the name means the global group, which the user is not in");
        assertEquals(Set.of(), onlySite.groupNames("shop"), "and the waiting list does not include it");

        // no global group of that name: the site's group is the one
        Actor siteGroup = Actor.resolved("u", List.of("/sites/shop/groups/managers"), "shop", n -> false);
        assertTrue(siteGroup.isMember("shop", "managers"));
        assertEquals(Set.of("managers"), siteGroup.groupNames("shop"));
    }

    @Test
    void theQueryLiteralDoublesQuotes() {
        assertEquals("o''brien", JcrCaseRepository.literal("o'brien"));
        assertEquals("'' OR [x] = ''", JcrCaseRepository.literal("' OR [x] = '"));
        assertEquals("plain", JcrCaseRepository.literal("plain"));
    }

    @Test
    void theLimiterKeepsAtMostMaxKeysAndEvictsTheOldest() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-08T10:00:00Z"));
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        RateLimiter limiter = new RateLimiter(clock, Duration.ofHours(1));
        for (int i = 0; i < RateLimiter.MAX_KEYS; i++) {
            now.set(now.get().plusMillis(1));
            assertTrue(limiter.allow("k" + i, 5));
        }
        assertEquals(RateLimiter.MAX_KEYS, limiter.size());
        // still inside the window: nothing expired, so the oldest quarter goes to make room for one new key
        now.set(now.get().plusMillis(1));
        assertTrue(limiter.allow("new", 5));
        assertEquals(RateLimiter.MAX_KEYS - RateLimiter.MAX_KEYS / 4 + 1, limiter.size());
        // after the window every old key has expired: they are dropped when the map is full again
        now.set(now.get().plus(Duration.ofHours(2)));
        for (int i = 0; i < RateLimiter.MAX_KEYS; i++) {
            limiter.allow("later" + i, 5);
        }
        assertTrue(limiter.size() <= RateLimiter.MAX_KEYS);
    }

    @Test
    void theLimiterCountsAfterTheFactWithoutConsumingWhenItOnlyAsks() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);
        RateLimiter limiter = new RateLimiter(clock, Duration.ofHours(1));
        assertTrue(limiter.hasRoom("u", 2));
        assertTrue(limiter.hasRoom("u", 2), "asking does not count");
        limiter.count("u");
        limiter.count("u");
        assertFalse(limiter.hasRoom("u", 2));
        assertFalse(limiter.hasRoom("u", 0));
    }

    @Test
    void aLinkPathIsOneSafePathOnTheSite() {
        assertTrue(Links.pathOf("/a" + "b".repeat(509)).isPresent(), "512 characters");
        assertTrue(Links.pathOf("/a" + "b".repeat(520)).isEmpty(), "too long");
        assertTrue(Links.pathOf("/a\u0001b").isEmpty(), "control character");
        assertTrue(Links.pathOf("/a\u007fb").isEmpty(), "DEL");
        assertTrue(Links.pathOf("/en/sites/s/home/p%20x.html").isPresent(), "an encoded space is fine");
        assertTrue(Links.pathOf("relative/path").isEmpty());
    }
}
