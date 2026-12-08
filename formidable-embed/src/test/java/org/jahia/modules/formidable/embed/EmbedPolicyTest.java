package org.jahia.modules.formidable.embed;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbedPolicyTest {

    private static final String HTTPS_EXAMPLE = "https://www.example.com";
    private static final String LOCAL_9000 = "http://localhost:9000";

    @Test
    void anHttpsOriginIsAccepted() {
        assertEquals(Optional.of(HTTPS_EXAMPLE), EmbedPolicy.normalize(HTTPS_EXAMPLE));
        assertEquals(Optional.of("https://www.example.com:8443"), EmbedPolicy.normalize("https://www.example.com:8443"));
        assertEquals(Optional.of("https://a.b-c.example"), EmbedPolicy.normalize("https://a.b-c.example"));
    }

    @Test
    void anOriginIsLowerCasedAndTrimmed() {
        assertEquals(Optional.of(HTTPS_EXAMPLE), EmbedPolicy.normalize("  HTTPS://WWW.Example.COM "));
    }

    @Test
    void httpIsAcceptedForLocalhostOnly() {
        assertEquals(Optional.of(LOCAL_9000), EmbedPolicy.normalize(LOCAL_9000));
        assertEquals(Optional.of("http://localhost"), EmbedPolicy.normalize("http://localhost"));
        assertTrue(EmbedPolicy.normalize("http://www.example.com").isEmpty());
        assertTrue(EmbedPolicy.normalize("http://localhost.example.com").isEmpty());
        assertTrue(EmbedPolicy.normalize("http://127.0.0.1:8080").isEmpty());
    }

    @Test
    void anythingButAnOriginIsRefused() {
        List<String> refused = Arrays.asList(null, "", "   ", "example.com", "//example.com", "ftp://example.com",
                "javascript:alert(1)", "https://", "https:///x", "https://example.com/", "https://example.com/path",
                "https://example.com?x=1", "https://example.com#top", "https://user@example.com",
                "https://*.example.com", "*", "https://example.com:", "https://example.com:0", "https://example.com:65536",
                "https://example.com:123456", "https://example.com:80a", "https://-example.com", "https://example-.com",
                "https://exa mple.com", "https://example.com; script-src 'unsafe-inline'", "https://example.com 'self'",
                "https://example.com,https://other.example", "https://example.com\nContent-Length: 0",
                "https://exämple.com", "https://example..com", "https://.example.com", "https://[::1]:8080");
        for (String value : refused) {
            assertTrue(EmbedPolicy.normalize(value).isEmpty(), "must be refused: " + value);
        }
    }

    @Test
    void validOriginsKeepsOrderDropsInvalidAndDuplicates() {
        List<String> origins = EmbedPolicy.validOrigins(Arrays.asList(HTTPS_EXAMPLE, "nope", "HTTPS://WWW.EXAMPLE.COM",
                LOCAL_9000, null));
        assertEquals(Arrays.asList(HTTPS_EXAMPLE, LOCAL_9000), origins);
        assertTrue(EmbedPolicy.validOrigins(null).isEmpty());
    }

    @Test
    void noHostMeansTheSiteItself() {
        assertEquals("frame-ancestors 'self'", EmbedPolicy.frameAncestors(Collections.emptyList()));
        assertEquals("frame-ancestors 'self'", EmbedPolicy.frameAncestors(null));
        assertEquals("frame-ancestors 'self'", EmbedPolicy.frameAncestors(Arrays.asList("garbage", "")));
    }

    @Test
    void theHeaderListsTheSiteThenTheAllowedHosts() {
        assertEquals("frame-ancestors 'self' https://www.example.com http://localhost:9000",
                EmbedPolicy.frameAncestors(Arrays.asList(HTTPS_EXAMPLE, LOCAL_9000)));
    }

    @Test
    void aMaliciousValueCannotAddADirective() {
        String header = EmbedPolicy.frameAncestors(Arrays.asList("https://ok.example; script-src *", HTTPS_EXAMPLE));
        assertEquals("frame-ancestors 'self' https://www.example.com", header);
        assertEquals(-1, header.indexOf(';'));
    }

    @Test
    void theHostsAttributeIsTheOriginsSeparatedBySpaces() {
        assertEquals("https://www.example.com http://localhost:9000",
                EmbedPolicy.hostsAttribute(Arrays.asList(HTTPS_EXAMPLE, LOCAL_9000)));
        assertEquals("", EmbedPolicy.hostsAttribute(Collections.emptyList()));
    }

    @Test
    void mergeKeepsOtherDirectivesAndReplacesFrameAncestors() {
        String ours = "frame-ancestors 'self' https://www.example.com";
        assertEquals(ours, EmbedPolicy.mergeFrameAncestors(null, ours));
        assertEquals(ours, EmbedPolicy.mergeFrameAncestors("  ", ours));
        assertEquals("default-src 'self'; img-src *; " + ours,
                EmbedPolicy.mergeFrameAncestors("default-src 'self'; frame-ancestors none; img-src *;", ours));
    }
}
